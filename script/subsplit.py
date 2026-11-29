#!/usr/bin/env python3
"""
subsplit: collects proxy subscriptions, checks the real exit country of every
server through Xray and builds these subscriptions (base64 lists of links):

  ru     servers that exit in the configured home country
  world  servers that exit outside the home country
  <cc>   up to three lists by exit country (subset_countries, e.g. ge, kz)
  bridge a subset of world whose entry address is in the home country

Requirements: Python 3.11+ and the Xray-core binary. No third-party modules.
Usage:  subsplit.py -c /etc/subsplit/config.toml [--dry-run] [-v]
"""
from __future__ import annotations

import argparse
import base64
import bisect
import fcntl
import gzip
import hashlib
import ipaddress
import json
import logging
import os
import socket
import subprocess
import sys
import tempfile
import time
import urllib.parse
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from dataclasses import dataclass
from pathlib import Path

try:
    import tomllib                      # Python 3.11+
except ModuleNotFoundError:             # Python 3.10: apt install python3-tomli
    import tomli as tomllib

log = logging.getLogger("subsplit")

LINK_SCHEMES = ("vless", "trojan", "vmess", "ss", "hysteria2", "hy2")
# IP-check services: the second measurement ("what checkers and banks see")
DEFAULT_GEO_URLS = [
    "https://ipinfo.io/json",
    "https://api.ip.sb/geoip",
    "https://ipwho.is/",
]
# Cloudflare trace on ordinary sites decides the exit country.
# A server with split routing can show different exits for sites and IP checkers.
DEFAULT_EXIT_URLS = [
    "https://www.cloudflare.com/cdn-cgi/trace",
    "https://chatgpt.com/cdn-cgi/trace",
]
DEFAULT_ENTRY_CIDR_URL = "https://raw.githubusercontent.com/Loyalsoldier/geoip/release/text/{cc}.txt"
q = urllib.parse.quote


class Unsupported(Exception):
    """A format or parameter the script does not support on purpose."""


@dataclass
class Server:
    link: str
    name: str
    source: str
    outbound: dict
    key: tuple
    cc: str | None = None
    exit_ip: str | None = None
    ms: int | None = None
    error: str | None = None
    entry_ip: str | None = None
    entry_home: bool | None = None
    check_cc: str | None = None          # what the IP-check services see
    check_ip: str | None = None

    @property
    def split(self) -> bool:
        return bool(self.cc and self.check_cc and self.cc != self.check_cc)


# ---------------------------------------------------------------- helpers

def b64d(s: str) -> bytes:
    s = "".join(s.split()).replace("-", "+").replace("_", "/")
    return base64.b64decode(s + "=" * (-len(s) % 4))


def clean(d):
    """Recursively removes empty values (None, '', [], {})."""
    if isinstance(d, dict):
        out = {}
        for k, v in d.items():
            v = clean(v)
            if v is None or v == "" or v == [] or v == {}:
                continue
            out[k] = v
        return out
    if isinstance(d, list):
        return [clean(v) for v in d]
    return d


def fmt_host(h: str) -> str:
    return f"[{h}]" if ":" in h else h


def flag(cc: str) -> str:
    return "".join(chr(0x1F1E6 + ord(c) - 65) for c in cc.upper()) if len(cc) == 2 else cc


# ------------------------------------------------- link -> Xray outbound

def stream_from_query(qs: dict, default_security: str) -> dict:
    net = (qs.get("type") or "tcp").lower()
    net = {"raw": "tcp", "splithttp": "xhttp"}.get(net, net)
    if net not in ("tcp", "ws", "grpc", "httpupgrade", "xhttp"):
        raise Unsupported(f"transport {net}")
    s: dict = {"network": net}
    path, host = qs.get("path", ""), qs.get("host", "")
    if net == "tcp" and qs.get("headerType") == "http":
        s["tcpSettings"] = {"header": {"type": "http", "request": {
            "path": [path or "/"], "headers": {"Host": [host] if host else []}}}}
    elif net == "ws":
        s["wsSettings"] = {"path": path or "/", "host": host}
    elif net == "httpupgrade":
        s["httpupgradeSettings"] = {"path": path or "/", "host": host}
    elif net == "grpc":
        s["grpcSettings"] = {"serviceName": qs.get("serviceName", "") or path,
                             "multiMode": qs.get("mode") == "multi",
                             "authority": qs.get("authority", "")}
    elif net == "xhttp":
        xs = {"path": path or "/", "host": host, "mode": qs.get("mode") or "auto"}
        if qs.get("extra", "").strip() not in ("", "null", "{}"):   # extra=null simply means "no extra"
            raw = qs["extra"]
            for cand in (raw, urllib.parse.unquote(raw), raw.replace("+", " ")):
                try:
                    xs["extra"] = json.loads(cand)
                    break
                except ValueError:
                    continue
            else:   # as v2rayNG does: an unparsable extra is dropped and the server is checked without it
                log.info("    xhttp extra not parsed (\"%s…\"), checking without it", raw[:60])
        s["xhttpSettings"] = xs

    sec = (qs.get("security") or default_security or "none").lower()
    if sec == "tls":
        s["security"] = "tls"
        s["tlsSettings"] = {"serverName": qs.get("sni") or qs.get("peer", ""),
                            "fingerprint": qs.get("fp", ""),
                            "alpn": [a for a in qs.get("alpn", "").split(",") if a]}
        if qs.get("allowInsecure") in ("1", "true") or qs.get("insecure") in ("1", "true"):
            raise Unsupported("TLS without certificate verification (allowInsecure)")
    elif sec == "reality":
        if not qs.get("pbk"):
            raise Unsupported("reality without pbk")
        s["security"] = "reality"
        s["realitySettings"] = {"serverName": qs.get("sni", ""),
                                "fingerprint": qs.get("fp") or "chrome",
                                "publicKey": qs["pbk"], "shortId": qs.get("sid", ""),
                                "spiderX": qs.get("spx", ""),
                                "mldsa65Verify": qs.get("pqv", "")}
    elif sec != "none":
        raise Unsupported(f"security {sec}")
    return s


def parse_vmess(link: str):
    j = json.loads(b64d(link[8:].split("#", 1)[0]))
    host, port = j["add"], int(j["port"])
    net = j.get("net") or "tcp"
    qs = {"type": net, "security": j.get("tls") or "none", "sni": j.get("sni", ""),
          "fp": j.get("fp", ""), "alpn": j.get("alpn", ""), "path": j.get("path", ""),
          "host": j.get("host", ""), "headerType": j.get("type", "")}
    if net == "grpc":
        qs["serviceName"], qs["mode"] = j.get("path", ""), ("multi" if j.get("type") == "multi" else "gun")
    ob = {"protocol": "vmess", "settings": {"vnext": [{"address": host, "port": port, "users": [{
        "id": j["id"], "alterId": int(j.get("aid") or 0), "security": j.get("scy") or "auto"}]}]},
        "streamSettings": stream_from_query(qs, "none")}
    return j.get("ps", ""), clean(ob), ("vmess", host, port, j["id"], net, qs["path"])


def parse_link(link: str):
    """-> (name, outbound, deduplication key)."""
    scheme = link.split("://", 1)[0].lower()
    if scheme not in LINK_SCHEMES:
        raise Unsupported(f"scheme {scheme}")
    if scheme == "vmess":
        return parse_vmess(link)
    if scheme == "ss" and "@" not in link.split("#", 1)[0]:          # ss://BASE64(everything)#name
        body, _, frag = link[5:].partition("#")
        link = "ss://" + b64d(body.split("?", 1)[0]).decode() + ("#" + frag if frag else "")
    u = urllib.parse.urlsplit(link)
    name = urllib.parse.unquote(u.fragment)
    qs = {k: v[-1] for k, v in urllib.parse.parse_qs(u.query, keep_blank_values=True).items()}
    user = urllib.parse.unquote(u.netloc.rpartition("@")[0])
    host, port = u.hostname, u.port
    if not host or not port:
        raise Unsupported("no address or port")

    if scheme == "vless":
        ob = {"protocol": "vless", "settings": {"vnext": [{"address": host, "port": port, "users": [{
            "id": user, "encryption": qs.get("encryption") or "none", "flow": qs.get("flow", "")}]}]},
            "streamSettings": stream_from_query(qs, "none")}
    elif scheme == "trojan":
        ob = {"protocol": "trojan", "settings": {"servers": [{"address": host, "port": port, "password": user}]},
              "streamSettings": stream_from_query(qs, "tls")}
    elif scheme == "ss":
        if qs.get("plugin"):
            raise Unsupported("shadowsocks with a plugin")
        if ":" not in user:
            user = b64d(user).decode()
        method, _, pw = user.partition(":")
        ob = {"protocol": "shadowsocks", "settings": {"servers": [
            {"address": host, "port": port, "method": method, "password": pw}]}}
    else:  # hysteria2 / hy2
        if qs.get("obfs"):
            raise Unsupported("hysteria2 with obfs")
        if qs.get("insecure") in ("1", "true"):
            raise Unsupported("hysteria2 without certificate verification")
        ob = {"protocol": "hysteria", "settings": {"address": host, "port": port, "version": 2},
              "streamSettings": {"network": "hysteria", "hysteriaSettings": {"version": 2, "auth": user},
                                 "security": "tls", "tlsSettings": {
                                     "serverName": qs.get("sni", ""),
                                     "alpn": [a for a in (qs.get("alpn") or "h3").split(",") if a]}}}
    key = (scheme.replace("hy2", "hysteria2"), host.lower(), port, user,
           qs.get("type", ""), qs.get("path", ""), qs.get("sni", ""))
    return name, clean(ob), key


# ------------------------------------------------- Xray outbound -> link

def _first(settings: dict, key: str):
    lst = settings.get(key)
    if lst:
        srv = lst[0]
        return srv.get("address"), srv.get("port"), {**srv, **(srv.get("users") or [{}])[0]}
    return settings.get("address"), settings.get("port"), settings      # Xray's "flat" format


def query_from_stream(ss: dict) -> dict:
    if (ss.get("sockopt") or {}).get("dialerProxy"):
        raise Unsupported("chain through dialerProxy")
    net = {"raw": "tcp", "splithttp": "xhttp"}.get(ss.get("network") or "tcp", ss.get("network") or "tcp")
    r: dict = {"type": net}
    if net == "tcp":
        hdr = (ss.get("tcpSettings") or ss.get("rawSettings") or {}).get("header") or {}
        if hdr.get("type") == "http":
            req = hdr.get("request") or {}
            hosts = (req.get("headers") or {}).get("Host") or []
            r.update(headerType="http", path=(req.get("path") or ["/"])[0], host=hosts[0] if hosts else "")
    elif net in ("ws", "httpupgrade"):
        w = ss.get(f"{net}Settings") or {}
        r.update(path=w.get("path", ""), host=w.get("host") or (w.get("headers") or {}).get("Host", ""))
    elif net == "grpc":
        g = ss.get("grpcSettings") or {}
        r.update(serviceName=g.get("serviceName", ""), mode="multi" if g.get("multiMode") else "gun",
                 authority=g.get("authority", ""))
    elif net == "xhttp":
        x = ss.get("xhttpSettings") or ss.get("splithttpSettings") or {}
        r.update(path=x.get("path", ""), host=x.get("host", ""), mode=x.get("mode", ""))
        if x.get("extra"):
            r["extra"] = json.dumps(x["extra"], separators=(",", ":"), ensure_ascii=False)
    else:
        raise Unsupported(f"transport {net}")

    sec = ss.get("security") or "none"
    if sec == "tls":
        t = ss.get("tlsSettings") or {}
        if t.get("allowInsecure"):
            raise Unsupported("TLS without certificate verification (allowInsecure)")
        r.update(security="tls", sni=t.get("serverName", ""), fp=t.get("fingerprint", ""),
                 alpn=",".join(t.get("alpn") or []))
    elif sec == "reality":
        x = ss.get("realitySettings") or {}
        r.update(security="reality", sni=x.get("serverName", ""), fp=x.get("fingerprint", ""),
                 pbk=x.get("publicKey") or x.get("password", ""), sid=x.get("shortId", ""),
                 spx=x.get("spiderX", ""), pqv=x.get("mldsa65Verify", ""))
    elif sec == "none":
        r["security"] = "none"
    else:
        raise Unsupported(f"security {sec}")
    return {k: v for k, v in r.items() if v not in (None, "")}


def outbound_to_link(ob: dict, name: str) -> str:
    p, st, ss = ob.get("protocol"), ob.get("settings") or {}, ob.get("streamSettings") or {}
    frag = "#" + q(name or "", safe="")
    enc = lambda d: urllib.parse.urlencode(d, quote_via=q, safe="")
    if p == "vless":
        h, port, u = _first(st, "vnext")
        r = query_from_stream(ss)
        r["encryption"] = u.get("encryption") or "none"
        if u.get("flow"):
            r["flow"] = u["flow"]
        return f"vless://{q(u['id'], safe='')}@{fmt_host(h)}:{port}?{enc(r)}{frag}"
    if p == "trojan":
        h, port, u = _first(st, "servers")
        return f"trojan://{q(u['password'], safe='')}@{fmt_host(h)}:{port}?{enc(query_from_stream(ss))}{frag}"
    if p == "shadowsocks":
        h, port, u = _first(st, "servers")
        if ss and (ss.get("network") or "tcp") not in ("tcp", "raw"):
            raise Unsupported("shadowsocks with a transport")
        ui = base64.urlsafe_b64encode(f"{u['method']}:{u['password']}".encode()).decode().rstrip("=")
        return f"ss://{ui}@{fmt_host(h)}:{port}{frag}"
    if p == "vmess":
        h, port, u = _first(st, "vnext")
        r = query_from_stream(ss)
        j = {"v": "2", "ps": name or "", "add": h, "port": str(port), "id": u["id"],
             "aid": str(u.get("alterId", 0)), "scy": u.get("security", "auto"), "net": r["type"],
             "type": r.get("headerType") or ("multi" if r.get("mode") == "multi" and r["type"] == "grpc" else "none"),
             "host": r.get("host", ""), "path": r.get("serviceName") or r.get("path", ""),
             "tls": "" if r.get("security") == "none" else r.get("security", ""),
             "sni": r.get("sni", ""), "alpn": r.get("alpn", ""), "fp": r.get("fp", "")}
        return "vmess://" + base64.b64encode(json.dumps(j, ensure_ascii=False).encode()).decode()
    if p in ("hysteria", "hysteria2"):
        if st.get("version", 2) != 2:
            raise Unsupported("hysteria v1")
        h, port = st.get("address"), st.get("port")
        if not h and st.get("servers"):
            h, port = st["servers"][0].get("address"), st["servers"][0].get("port")
        auth = (ss.get("hysteriaSettings") or {}).get("auth") or st.get("password", "")
        t = ss.get("tlsSettings") or {}
        if t.get("allowInsecure"):
            raise Unsupported("hysteria2 without certificate verification")
        if ss.get("finalmask"):
            log.debug("hysteria2 %s: finalmask is not carried over into the link", name)
        r = {"sni": t.get("serverName", ""), "alpn": ",".join(t.get("alpn") or [])}
        return f"hysteria2://{q(auth, safe='')}@{fmt_host(h)}:{port}?{enc({k: v for k, v in r.items() if v})}{frag}"
    raise Unsupported(f"protocol {p}")


def links_from_json(data) -> list[str]:
    configs = data if isinstance(data, list) else [data]
    out = []
    for c in configs:
        if not isinstance(c, dict):
            continue
        obs = c.get("outbounds") if "outbounds" in c else [c]
        ob = next((o for o in obs if o.get("tag") == "proxy"), None) or \
            next((o for o in obs if o.get("protocol") not in ("freedom", "blackhole", "dns")), None)
        name = c.get("remarks") or (ob or {}).get("tag", "")
        if not ob:
            continue
        if ob.get("proxySettings"):
            log.warning("  skipping \"%s\": chain through proxySettings", name)
            continue
        try:
            out.append(outbound_to_link(ob, name))
        except Unsupported as e:
            log.warning("  skipping \"%s\": %s", name, e)
    return out


def links_from_payload(text: str) -> list[str]:
    t = text.strip().lstrip("﻿")
    if not t:
        return []
    if t[0] in "[{":
        return links_from_json(json.loads(t))
    if t.startswith(("proxies:", "port:", "mixed-port:", "log-level:")) or "\nproxies:" in t:
        raise Unsupported("the response is in Clash format, change user_agent")
    if "://" not in t:
        t = b64d(t).decode("utf-8", "replace")
    return [line.strip() for line in t.splitlines() if "://" in line]


def relabel(link: str, name: str) -> str:
    if link.startswith("vmess://"):
        j = json.loads(b64d(link[8:]))
        j["ps"] = name
        return "vmess://" + base64.b64encode(json.dumps(j, ensure_ascii=False).encode()).decode()
    return link.split("#", 1)[0] + "#" + q(name, safe="")


# ---------------------------------------------------------------- collecting

MAX_FETCH = 20_000_000          # a huge response must not eat the memory
CIDR_TTL = 20 * 3600            # a network list is refreshed at most once in 20 hours


def fetch(url: str, ua: str, timeout: int, headers: dict | None = None) -> str:
    req = urllib.request.Request(url, headers={"User-Agent": ua, "Accept": "*/*", "Accept-Encoding": "gzip"})
    for name, value in (headers or {}).items():
        # Device IDs and other custom headers are sent only to the configured URL.
        if not isinstance(value, str) or "\r" in value or "\n" in value:
            raise ValueError("subscription headers must contain single-line strings")
        req.add_unredirected_header(name, value)
    with urllib.request.urlopen(req, timeout=timeout) as r:
        if r.headers.get("Content-Encoding", "").lower() == "gzip":
            with gzip.GzipFile(fileobj=r) as decoded:
                data = decoded.read(MAX_FETCH + 1)
        else:
            data = r.read(MAX_FETCH + 1)
    if len(data) > MAX_FETCH:
        raise ValueError(f"response is larger than {MAX_FETCH // 1_000_000} MB")
    return data.decode("utf-8", "replace")


def collect(cfg: dict, state: Path) -> list[Server]:
    servers, seen = [], set()
    cache_dir = state / "cache"
    cache_dir.mkdir(parents=True, exist_ok=True, mode=0o700)
    exclude = {("hysteria2" if p == "hy2" else p) for p in cfg.get("exclude_protocols", [])}
    for src in cfg["sources"]:
        sname = src["name"]
        cache = cache_dir / f"{sname}.txt"
        try:
            if src.get("file"):                      # subscription content from a local file
                text = Path(src["file"]).read_text(encoding="utf-8")
            else:
                text = fetch(src["url"], src.get("user_agent", "v2rayNG/1.10.30"),
                             cfg.get("fetch_timeout", 30), src.get("headers"))
            links = links_from_payload(text)
            if not links:
                raise ValueError("empty response")
            cache.write_text("\n".join(links))
            cache.chmod(0o600)
            log.info("%s: links received: %d", sname, len(links))
        except Exception as e:                                       # noqa: BLE001
            if cache.exists():
                links = cache.read_text().splitlines()
                log.warning("%s: download failed (%s), using the cache (%d)", sname, e, len(links))
            else:
                log.error("%s: download failed (%s), no cache", sname, e)
                continue
        filtered = 0
        for link in links:
            proto = link.split("://", 1)[0].lower().replace("hy2", "hysteria2")
            if proto in exclude:
                filtered += 1
                continue
            try:
                name, ob, key = parse_link(link)
            except Unsupported as e:
                log.info("  %s: skipped (%s)", sname, e)
                continue
            except Exception as e:                                   # noqa: BLE001
                log.warning("  %s: link not parsed (%s: %s)", sname, type(e).__name__, e)
                continue
            if key[1] in ("0.0.0.0", "127.0.0.1", "localhost") or key[2] in (0, 1):
                log.info("  %s: skipping the stub \"%s\"", sname, name)
                continue
            if key in seen:
                continue
            seen.add(key)
            servers.append(Server(link, name, sname, ob, key))
        if filtered:
            log.info("  %s: excluded by the protocol filter: %d", sname, filtered)
    return servers


# ------------------------------------------------------------ entry in the home country

class CidrSet:
    """Fast "is the IP in the network list" check (binary search over ranges)."""

    def __init__(self, lines):
        rng = {4: [], 6: []}
        self.size = 0
        for line in lines:
            line = line.split("#", 1)[0].strip()
            if line:
                n = ipaddress.ip_network(line, strict=False)
                rng[n.version].append((int(n.network_address), int(n.broadcast_address)))
                self.size += 1
        self.r = {}
        for v, lst in rng.items():
            lst.sort()
            merged = []
            for a, b in lst:
                if merged and a <= merged[-1][1] + 1:
                    merged[-1] = (merged[-1][0], max(merged[-1][1], b))
                else:
                    merged.append((a, b))
            self.r[v] = ([a for a, _ in merged], [b for _, b in merged])

    def __contains__(self, ip: str) -> bool:
        a = ipaddress.ip_address(ip)
        starts, ends = self.r[a.version]
        i = bisect.bisect_right(starts, int(a)) - 1
        return i >= 0 and int(a) <= ends[i]


def load_entry_cidrs(cfg: dict, state: Path, home: str) -> CidrSet | None:
    template = cfg.get("entry_cidr_url", DEFAULT_ENTRY_CIDR_URL)
    if template == DEFAULT_ENTRY_CIDR_URL.replace("{cc}", "ru"):
        template = DEFAULT_ENTRY_CIDR_URL
    url = template.replace("{cc}", home.lower())
    cache_key = hashlib.sha256(url.encode()).hexdigest()[:16]
    cache = state / f"entry_cidrs_{home.lower()}_{cache_key}.txt"
    if cache.exists() and time.time() - cache.stat().st_mtime < CIDR_TTL:
        return CidrSet(cache.read_text().splitlines())
    try:
        txt = fetch(url, "curl/8.5.0", 60)
        cs = CidrSet(txt.splitlines())
        if not cs.size:
            raise ValueError("empty network list")
        cache.write_text(txt)
        return cs
    except Exception as e:                                           # noqa: BLE001
        if cache.exists():
            log.warning("the home country network list was not downloaded (%s), using the cache", e)
            return CidrSet(cache.read_text().splitlines())
        log.error("the home country network list is unavailable (%s): the bridge group will not be built", e)
        return None


def resolve(host: str) -> str | None:
    try:
        ipaddress.ip_address(host)
        return host
    except ValueError:
        pass
    try:
        infos = socket.getaddrinfo(host, None, type=socket.SOCK_STREAM)
        v4 = [i[4][0] for i in infos if i[0] == socket.AF_INET]
        return (v4 or [infos[0][4][0]])[0]
    except OSError:
        return None


def mark_entries(servers: list[Server], cidrs: CidrSet) -> None:
    with ThreadPoolExecutor(16) as ex:
        ips = list(ex.map(lambda s: resolve(s.key[1]), servers))
    for s, ip in zip(servers, ips):
        s.entry_ip = ip
        s.entry_home = (ip in cidrs) if ip else None


# ------------------------------------------------------------ checking

def xray_test(xray: str, obs: list[dict]) -> str | None:
    """One `xray run -test` for a set of outbounds; None means everything was accepted."""
    conf = {"log": {"loglevel": "none"},
            "outbounds": [{**ob, "tag": f"t{i}"} for i, ob in enumerate(obs)]}
    with tempfile.NamedTemporaryFile("w", suffix=".json", delete=False) as f:
        json.dump(conf, f)
    try:
        r = subprocess.run([xray, "run", "-test", "-c", f.name], capture_output=True, text=True, timeout=120)
        return None if r.returncode == 0 else ((r.stdout + r.stderr).strip().splitlines() or ["?"])[-1][-300:]
    finally:
        os.unlink(f.name)


def xray_check_all(xray: str, obs: list[dict]) -> list[str | None]:
    """Everything in one process; if something is rejected, bisect to find the culprits."""
    errs: list[str | None] = [None] * len(obs)

    def rec(idx: list[int]) -> None:
        if not idx:
            return
        e = xray_test(xray, [obs[i] for i in idx])
        if e is None:
            return
        if len(idx) == 1:
            errs[idx[0]] = e
            return
        rec(idx[:len(idx) // 2])
        rec(idx[len(idx) // 2:])

    rec(list(range(len(obs))))
    return errs


def xray_check(xray: str, ob: dict) -> str | None:
    return xray_test(xray, [ob])


def extract_geo(body: str):
    """JSON of an IP-check service or Cloudflare trace text (ip=…, loc=…)."""
    t = body.strip()
    if t.startswith("{"):
        d = json.loads(t)
        cc = next((d[k] for k in ("country_code", "countryCode", "country")
                   if isinstance(d.get(k), str) and len(d[k]) == 2), None)
        return (cc.upper() if cc else None), (d.get("ip") or d.get("query"))
    kv = dict(line.split("=", 1) for line in t.splitlines() if "=" in line)
    loc = kv.get("loc", "")
    return (loc.upper() if len(loc) == 2 and loc != "XX" else None), kv.get("ip")


def probe(port: int, urls: list[str], timeout: int):
    opener = urllib.request.build_opener(urllib.request.ProxyHandler(
        {"http": f"http://127.0.0.1:{port}", "https": f"http://127.0.0.1:{port}"}))
    err = None
    for url in urls:
        t0 = time.monotonic()
        try:
            req = urllib.request.Request(url, headers={"User-Agent": "curl/8.5.0", "Accept": "*/*"})
            with opener.open(req, timeout=timeout) as r:
                cc, ip = extract_geo(r.read().decode("utf-8", "replace"))
            if cc:
                return cc, ip, int((time.monotonic() - t0) * 1000), None
            err = f"{url}: no country code in the response"
        except Exception as e:                                       # noqa: BLE001
            err = f"{type(e).__name__}: {e}"[:200]
    return None, None, None, err


def wait_port(port: int, timeout: float) -> bool:
    end = time.monotonic() + timeout
    while time.monotonic() < end:
        with socket.socket() as s:
            s.settimeout(0.5)
            if s.connect_ex(("127.0.0.1", port)) == 0:
                return True
        time.sleep(0.3)
    return False


def probe_all(cfg: dict, servers: list[Server]) -> None:
    xray, base = cfg["xray"], int(cfg.get("base_port", 20000))
    # While the check runs, the local inbounds are reachable by everyone on the host: only the geo
    # services are let through, the rest goes to blackhole (the first outbound is the default route).
    urls = (cfg.get("exit_urls") or DEFAULT_EXIT_URLS) + (cfg.get("geo_urls") or DEFAULT_GEO_URLS)
    hosts = sorted({urllib.parse.urlsplit(u).hostname for u in urls if urllib.parse.urlsplit(u).hostname})
    ip_hosts = [h for h in hosts if all(c.isdigit() or c in ".:" for c in h)]
    dom_hosts = [f"full:{h}" for h in hosts if h not in ip_hosts]
    conf = {"log": {"loglevel": "none"}, "inbounds": [],
            "outbounds": [{"tag": "deny", "protocol": "blackhole"}], "routing": {"rules": []}}
    for i, s in enumerate(servers):
        conf["inbounds"].append({"tag": f"in{i}", "listen": "127.0.0.1", "port": base + i, "protocol": "http"})
        conf["outbounds"].append({**s.outbound, "tag": f"out{i}"})
        if dom_hosts:
            conf["routing"]["rules"].append({"type": "field", "inboundTag": [f"in{i}"], "domain": dom_hosts, "outboundTag": f"out{i}"})
        if ip_hosts:
            conf["routing"]["rules"].append({"type": "field", "inboundTag": [f"in{i}"], "ip": ip_hosts, "outboundTag": f"out{i}"})
    with tempfile.NamedTemporaryFile("w", suffix=".json", delete=False) as f:
        json.dump(conf, f)
    os.chmod(f.name, 0o600)
    proc = subprocess.Popen([xray, "run", "-c", f.name], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    try:
        if not (wait_port(base, 20) and wait_port(base + len(servers) - 1, 20)):
            raise RuntimeError("Xray did not open the local ports")
        geo = cfg.get("geo_urls") or DEFAULT_GEO_URLS
        exits = cfg.get("exit_urls") or DEFAULT_EXIT_URLS
        timeout = int(cfg.get("probe_timeout", 10))

        def both(i):
            site = probe(base + i, exits, timeout)
            # the sites did not answer, so the server is most likely dead: one attempt through a checker
            chk = probe(base + i, geo if site[0] else geo[:1], timeout)
            return site, chk

        with ThreadPoolExecutor(int(cfg.get("workers", 16))) as ex:
            results = list(ex.map(both, range(len(servers))))
        for s, (site, chk) in zip(servers, results):
            main = site if site[0] else chk          # the country comes from the sites; if they are unreachable, from the checkers
            s.cc, s.exit_ip, s.ms = main[0], main[1], main[2]
            s.error = None if main[0] else (site[3] or chk[3])
            s.check_cc, s.check_ip = chk[0], chk[1]
    finally:
        proc.terminate()
        try:
            proc.wait(10)
        except subprocess.TimeoutExpired:
            proc.kill()
        os.unlink(f.name)


# --------------------------------------------------------------- output

def write_sub(path: Path, links: list[str], keep_prev: bool, mode: int = 0o640) -> None:
    if not links and keep_prev and path.exists():
        log.warning("%s: no new servers, keeping the previous file", path.name)
        return
    tmp = path.with_name(path.name + ".tmp")
    tmp.write_text(base64.b64encode("\n".join(links).encode()).decode())
    tmp.chmod(mode)            # 0640: readable only by the owner and the nginx group (www-data)
    os.replace(tmp, path)


def country_lists(cfg: dict, home: str) -> list[str]:
    """Country codes for the separate lists: subset_countries (up to three), without the home country and repeats."""
    raw = cfg.get("subset_countries")
    if raw is None:                                        # old config: a single country
        raw = [cfg.get("subset_country", "GE")]
    out: list[str] = []
    for cc in raw:
        cc = str(cc).strip().upper()
        if len(cc) == 2 and cc.isascii() and cc.isalpha() and cc != home and cc not in out:
            out.append(cc)
    return out[:3]


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("-c", "--config", default="/etc/subsplit/config.toml")
    ap.add_argument("--dry-run", action="store_true", help="check and print the report without publishing lists")
    ap.add_argument("-v", "--verbose", action="store_true")
    a = ap.parse_args()
    logging.basicConfig(level=logging.DEBUG if a.verbose else logging.INFO,
                        format="%(asctime)s %(levelname)s %(message)s", stream=sys.stderr)

    with open(a.config, "rb") as f:
        cfg = tomllib.load(f)
    home = cfg.get("home_country", "RU").strip().upper()
    if len(home) != 2 or not home.isascii() or not home.isalpha():
        log.error("home_country must be a two-letter country code")
        return 1
    state = Path(cfg.get("state_dir", "/var/lib/subsplit"))
    state.mkdir(parents=True, exist_ok=True, mode=0o700)
    lock = open(state / "lock", "w")
    try:
        fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
    except BlockingIOError:
        log.error("another instance is already running")
        return 1

    servers = collect(cfg, state)
    if not servers:
        log.error("no servers to check")
        return 2

    errs = xray_check_all(cfg["xray"], [s.outbound for s in servers])
    for s, e in zip(servers, errs):
        if e:
            log.warning("  %s \"%s\": Xray rejected the config: %s", s.source, s.name, e)
    servers = [s for s, e in zip(servers, errs) if not e]
    log.info("checking the exit through %d servers", len(servers))
    probe_all(cfg, servers)
    cidrs = load_entry_cidrs(cfg, state, home)
    if cidrs:
        mark_entries(servers, cidrs)

    ok = sorted((s for s in servers if s.cc), key=lambda s: s.ms or 10**9)
    for s in servers:
        if not s.cc:
            log.info("  unreachable: %s \"%s\" (%s)", s.source, s.name, s.error)
    groups = {"ru": [s for s in ok if s.cc == home],
              "world": [s for s in ok if s.cc != home]}
    for cc in country_lists(cfg, home):                    # up to three per-country lists: ge, kz, …
        key = "country-ru" if cc == "RU" else cc.lower()
        groups[key] = [s for s in ok if s.cc == cc]
    if cidrs:
        groups["bridge"] = [s for s in ok if s.cc != home and s.entry_home]
    splits = [s for s in ok if s.split]
    if splits:
        log.info("split routing (sites ≠ checkers): %s",
                 ", ".join(f"{s.name} {s.cc}/{s.check_cc}" for s in splits))
    log.info("result: %d of %d work; %s", len(ok), len(servers),
             " ".join(f"{k}={len(v)}" for k, v in groups.items()))

    report = [{"source": s.source, "name": s.name, "exit_country": s.cc, "exit_ip": s.exit_ip,
               "checker_country": s.check_cc, "checker_ip": s.check_ip, "split": s.split,
               "entry_ip": s.entry_ip, "entry_home": s.entry_home,
               "entry_ru": s.entry_home if home == "RU" else None, "ms": s.ms, "error": s.error}
              for s in servers]
    (state / "status.json").write_text(json.dumps(report, ensure_ascii=False, indent=1))
    if a.dry_run:
        for s in ok:
            entry = {True: f"entry {home}", False: "", None: "entry ?"}[s.entry_home]
            chk = f"checkers {s.check_cc}" if s.split else ""
            print(f"{s.cc}  {s.ms:>5} ms  {entry:8s} {chk:10s} {s.source:10s} {s.name}")
        return 0
    if not ok:
        log.error("no server answered, so the subscriptions are left untouched (no network on the host?)")
        return 3

    tmpl = cfg.get("name_template", "{flag} {cc}{split} | {name} | {source}")
    out_dir = Path(cfg["out_dir"])
    out_dir.mkdir(parents=True, exist_ok=True)
    files = {g: f"{g}.txt" for g in groups}
    files.update({k: v for k, v in cfg.get("outputs", {}).items() if k in ("ru", "world", "bridge") and k in groups})
    published_home = state / "published_home_country"
    same_home = published_home.exists() and published_home.read_text().strip() == home
    # lists of countries that are no longer in the config are not served
    for f in out_dir.glob("*.txt"):
        if f.name not in files.values():
            log.info("removing the stale list %s", f.name)
            f.unlink()
    for g, members in groups.items():
        links = [relabel(s.link, tmpl.format(flag=flag(s.cc), cc=s.cc, name=s.name, source=s.source, ms=s.ms,
                                             split=f" ⇄{s.check_cc}" if s.split else "", checker=s.check_cc or ""))
                 for s in members]
        keep_previous = cfg.get("keep_previous_if_empty", True) and (g not in ("ru", "world", "bridge") or same_home)
        write_sub(out_dir / files[g], links, keep_previous,
                  int(str(cfg.get("out_mode", "640")), 8))
    published_home.write_text(home)
    return 0


if __name__ == "__main__":
    sys.exit(main())
