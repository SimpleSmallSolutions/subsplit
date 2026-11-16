# mock: subscriptions, the list of Russian networks and the geo services
import json, base64, threading, http.server, socketserver, sys
U='11111111-2222-3333-4444-555555555555'
def vl(ip,name): return f"vless://{U}@{ip}:41000?type=tcp&security=none#{name}"
sub1 = "\n".join([vl("127.0.0.2","Georgia?"), vl("127.0.0.5","dead"),
                  f"vless://{U}@0.0.0.0:1?type=tcp#❌ stub", vl("127.0.0.2","Georgia?")])  # duplicate
cfg2 = [{"remarks":"DE via RU","outbounds":[{"tag":"proxy","protocol":"vless","settings":{"vnext":[{"address":"127.0.0.3","port":41000,"users":[{"id":U,"encryption":"none"}]}]},"streamSettings":{"network":"tcp"},"mux":{"enabled":True}},{"tag":"direct","protocol":"freedom"}],"inbounds":[],"routing":{"rules":[]}},
        {"remarks":"Russia","outbounds":[{"tag":"proxy","protocol":"vless","settings":{"vnext":[{"address":"127.0.0.4","port":41000,"users":[{"id":U,"encryption":"none"}]}]},"streamSettings":{"network":"tcp"}}],"inbounds":[],"routing":{"rules":[]}}]
ru = "\n".join([f"10.{i//250}.{i%250}.0/24" for i in range(1200)] + ["127.0.0.3/32", "127.0.0.4/32"])
class H(http.server.BaseHTTPRequestHandler):
    def log_message(self,*a): pass
    def do_GET(self):
        p=self.server.server_address[1]
        if p==8000:
            body={"/sub1":base64.b64encode(sub1.encode()).decode(),"/sub2":json.dumps(cfg2),"/ru.txt":ru}.get(self.path,"")
        else:
            cc={8101:"GE",8102:"DE",8103:"RU"}[p]; ip=f"203.0.113.{p-8100}"
            body = f"fl=1\nip={ip}\nloc={cc}\n" if self.path.startswith("/cdn-cgi/trace") else json.dumps({"ip":ip,"country":cc})
        b=body.encode(); self.send_response(200); self.send_header("Content-Length",str(len(b))); self.end_headers(); self.wfile.write(b)
class T(socketserver.ThreadingMixIn, http.server.HTTPServer): daemon_threads=True
for host,port in [("127.0.0.9",8000),("127.0.0.1",8101),("127.0.0.1",8102),("127.0.0.1",8103)]:
    threading.Thread(target=T((host,port),H).serve_forever,daemon=True).start()
print("mock up", flush=True); threading.Event().wait()
