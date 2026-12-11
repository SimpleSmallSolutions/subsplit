package com.samas.subsplit.ui

import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.samas.subsplit.AppConfig
import com.samas.subsplit.R
import com.samas.subsplit.core.DEFAULT_UA
import com.samas.subsplit.core.Group
import com.samas.subsplit.core.Links
import com.samas.subsplit.core.PROTOCOLS
import com.samas.subsplit.core.ServerResult
import com.samas.subsplit.core.Source
import com.samas.subsplit.core.StaticEntry
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal val pad = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)

@Composable
internal fun Section(title: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Card(modifier.fillMaxWidth().then(pad)) {
        Column(Modifier.padding(12.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            // small text (12–13sp) without its own line height inherited 24sp from bodyLarge, so a dense default style is set
            androidx.compose.material3.ProvideTextStyle(MaterialTheme.typography.bodyMedium) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }
            }
        }
    }
}

// ============================================================= Lists

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ListsScreen(vm: AppViewModel) {
    val ctx = LocalContext.current
    val cfg by vm.config.collectAsStateWithLifecycle()
    val snap by vm.snapshot.collectAsStateWithLifecycle()
    val st = snap.status
    val vpn = snap.vpn
    val log = snap.log
    val running by vm.running.collectAsStateWithLifecycle()
    val wifiPending by vm.wifiPending.collectAsStateWithLifecycle()
    val configReset by vm.configReset.collectAsStateWithLifecycle()
    var showLog by remember { mutableStateOf(false) }
    val base = cfg.serverBase

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        // A corrupted config was rebuilt: say what was lost and that the address and Tasker key are new
        if (configReset) Row(pad, verticalAlignment = Alignment.CenterVertically) {
            Text("⚠ " + tr(R.string.config_reset_warn), Modifier.weight(1f), fontSize = 13.sp,
                color = MaterialTheme.colorScheme.error)
            TextButton({ vm.dismissConfigReset() }) { Text(tr(R.string.btn_got_it)) }
        }
        // The receiver is fail closed: without a key every Tasker command is rejected
        if (cfg.taskerKey.isEmpty()) Text("⚠ " + tr(R.string.tasker_key_empty_warn), pad,
            fontSize = 13.sp, color = MaterialTheme.colorScheme.error)
        Section(tr(R.string.sec_check)) {
            val fmt = SimpleDateFormat("d MMM HH:mm", Locale.getDefault())
            Text(st?.let { tr(R.string.check_last, fmt.format(Date(it.finishedAt)), it.working, it.checked) } ?: tr(R.string.check_never))
            st?.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (wifiPending) Text(tr(R.string.check_wifi_pending), color = MaterialTheme.colorScheme.tertiary)
            if (vpn) Text(tr(R.string.check_vpn_warning),
                color = MaterialTheme.colorScheme.error, fontSize = 13.sp)
            Spacer(Modifier.height(8.dp))
            if (running) LinearProgressIndicator(Modifier.fillMaxWidth())
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (running) Button(onClick = { vm.cancelRun() }) { Text(tr(R.string.btn_stop_check)) }
                else Button(onClick = { vm.runNow() }) { Text(tr(R.string.btn_check_now)) }
                OutlinedButton(onClick = { showLog = !showLog }) { Text(tr(if (showLog) R.string.btn_hide_log else R.string.btn_log)) }
            }
            if (showLog) {
                Spacer(Modifier.height(6.dp))
                Text(log.lines().takeLast(80).joinToString("\n"), fontFamily = FontFamily.Monospace, fontSize = 11.sp, lineHeight = 13.sp)
            }
        }

        Section(tr(R.string.sec_server)) {
            // The setting says what was asked for; serverState says what the service actually managed.
            val server by vm.serverState.collectAsStateWithLifecycle()
            // Only a recorded failure counts as down: Stopped with the switch on is the moment before the
            // service has started, and showing an error there would flash on every launch.
            val up = server !is com.samas.subsplit.ServerState.Failed
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(when {
                    !cfg.keepServer -> tr(R.string.server_off)
                    up -> tr(R.string.server_on, cfg.serverPort)
                    else -> "✗ " + tr(R.string.server_not_running)
                }, Modifier.weight(1f), fontSize = 13.sp, color = if (cfg.keepServer && !up) MaterialTheme.colorScheme.error else androidx.compose.ui.graphics.Color.Unspecified)
                Switch(checked = cfg.keepServer, onCheckedChange = { v -> vm.update { it.copy(keepServer = v) } })
            }
            if (cfg.keepServer && !up) {
                (server as? com.samas.subsplit.ServerState.Failed)?.let { f ->
                    Text(tr(when (f.reason) {
                        com.samas.subsplit.ServerState.Reason.PORT_BUSY -> R.string.server_failed_port
                        com.samas.subsplit.ServerState.Reason.START_BLOCKED -> R.string.server_failed_blocked
                        com.samas.subsplit.ServerState.Reason.OTHER -> R.string.server_failed_other
                    }, f.port), fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                }
                OutlinedButton({ vm.retryServer() }) { Text(tr(R.string.btn_retry)) }
            }
        }

        val home = cfg.engine.homeCode()
        val previousHome = st?.homeCountry
        val homeChanged = st != null && previousHome != home
        if (homeChanged) Text(tr(R.string.home_recheck), pad, fontSize = 13.sp)
        for (g in Group.all(cfg.engine)) {
            val list = if (homeChanged && (g == Group.RU || g == Group.WORLD || g == Group.BRIDGE)) emptyList()
                else st?.groups?.get(g).orEmpty()
            var open by remember { mutableStateOf(false) }
            Section("${g.title(home)} · ${list.size}") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { ctx.copy(ctx.getString(R.string.clip_links, g.key), list.joinToString("\n") { it.link }) }, enabled = list.isNotEmpty()) { Text(tr(R.string.btn_links)) }
                    OutlinedButton(onClick = { ctx.copy(ctx.getString(R.string.clip_url, g.key), base + g.file) }) { Text(tr(R.string.btn_address)) }
                    OutlinedButton(onClick = { ctx.addToV2rayNg(base + g.file, "Subsplit ${g.key}") }) { Text(tr(R.string.btn_to_v2rayng)) }
                    TextButton(onClick = { open = !open }, enabled = list.isNotEmpty()) { Text(tr(if (open) R.string.btn_collapse else R.string.btn_show)) }
                }
                cfg.engine.ruleSets.firstOrNull { it.id == cfg.engine.listRuleSets[g.key] }?.let { set ->
                    Text(tr(R.string.list_with_rules, set.name, g.routedFile), fontSize = 12.sp, color = MaterialTheme.colorScheme.outline)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = { ctx.copy(ctx.getString(R.string.clip_url, "${g.key}-r"), base + g.routedFile) }) { Text(tr(R.string.btn_address)) }
                        OutlinedButton(onClick = { ctx.addToV2rayNg(base + g.routedFile, ctx.getString(R.string.sub_name_rules, g.key)) }) { Text(tr(R.string.btn_to_v2rayng)) }
                    }
                }
                if (open) list.forEach { ServerRow(it, previousHome) }
            }
        }
        val routedN = cfg.statics.count { it.enabled && Group.ROUTED in it.groups }
        if (routedN > 0 || cfg.engine.routedRuleSetId.isNotEmpty()) Section("${Group.ROUTED.title} · $routedN") {
            val set = cfg.engine.ruleSets.firstOrNull { it.id == cfg.engine.routedRuleSetId }
            Text(if (set != null) tr(R.string.routed_set, set.name) else tr(R.string.routed_no_set),
                fontSize = 12.sp, color = MaterialTheme.colorScheme.outline)
            RoutedButtons(vm)
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun ServerRow(s: ServerResult, homeCountry: String?) {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxWidth().clickable { ctx.copy(s.name, s.link) }.padding(vertical = 6.dp)) {
        val head = if (s.isStatic) tr(R.string.row_own) else
            listOfNotNull(s.country?.let { Links.flag(it) + " " + it }, s.ms?.let { tr(R.string.row_ms, it) },
                if (s.entryHome == true && homeCountry != null) tr(R.string.row_entry_home, homeCountry) else null,
                if (s.split) tr(R.string.row_checkers_see, s.checkerCountry ?: "?") else null).joinToString(" · ")
        Text(head, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
        Text("${s.name}  ·  ${s.source}", fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        s.exitIp?.let {
            Text(tr(R.string.row_exit, it) + (if (s.split) " (" + tr(R.string.row_checkers_ip, s.checkerIp ?: "?") + ")" else "") +
                (s.entryIp?.let { e -> ", " + tr(R.string.row_entry, e) } ?: ""),
                fontSize = 11.sp, color = MaterialTheme.colorScheme.outline)
        }
    }
    HorizontalDivider()
}

// ============================================================= Subscriptions

@Composable
fun SourcesScreen(vm: AppViewModel) {
    val cfg by vm.config.collectAsStateWithLifecycle()
    var edit by remember { mutableStateOf<Pair<Int, Source>?>(null) }
    var deleting by remember { mutableStateOf<Pair<Int, Source>?>(null) }
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            if (cfg.sources.isEmpty()) Text(tr(R.string.sources_empty), pad)
            cfg.sources.forEachIndexed { i, s ->
                Card(pad.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(s.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val inl = s.content
                            if (inl != null) {
                                val n = remember(inl) { runCatching { Links.fromPayload(inl).size }.getOrDefault(0) }
                                Text(tr(R.string.source_pasted, n), fontSize = 12.sp)
                            } else {
                                Text(maskUrl(s.url), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("User-Agent: ${s.userAgent}", fontSize = 12.sp, color = MaterialTheme.colorScheme.outline, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        Switch(s.enabled, { v -> vm.update { c -> c.copy(sources = c.sources.mapIndexed { j, x -> if (j == i) x.copy(enabled = v) else x }) } })
                        IconButton({ edit = i to s }) { Icon(Icons.Filled.Edit, tr(R.string.cd_edit)) }
                        IconButton({ deleting = i to s }) { Icon(Icons.Filled.Delete, tr(R.string.cd_delete)) }
                    }
                }
            }
            Spacer(Modifier.height(80.dp))
        }
        FloatingActionButton({ edit = -1 to Source("", "") }, Modifier.align(Alignment.BottomEnd).padding(16.dp)) { Icon(Icons.Filled.Add, tr(R.string.cd_add)) }
    }
    // One tap on the bin used to delete at once, right next to the edit pencil, taking the URL with it.
    deleting?.let { (i, src) ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text(tr(R.string.dlg_delete_set, src.name)) },
            confirmButton = { TextButton({
                vm.update { c -> c.copy(sources = c.sources.filterIndexed { j, x -> !(j == i && x == src) }) }
                deleting = null
            }) { Text(tr(R.string.btn_delete)) } },
            dismissButton = { TextButton({ deleting = null }) { Text(tr(R.string.btn_cancel)) } })
    }
    edit?.let { (idx, src) ->
        SourceDialog(src, onDismiss = { edit = null }) { s ->
            vm.update { c -> c.copy(sources = if (idx < 0) c.sources + s else c.sources.mapIndexed { j, x -> if (j == idx) s else x }) }
            edit = null
        }
    }
}

private fun maskUrl(u: String): String {
    val tail = u.substringAfterLast('/')
    return if (tail.length > 8) u.removeSuffix(tail) + tail.take(4) + "…" + tail.takeLast(2) else u
}

/** Text from the clipboard (or null). */
@Composable
internal fun clipboardReader(): () -> String? {
    val ctx = LocalContext.current
    return {
        ctx.getSystemService(android.content.ClipboardManager::class.java)
            .primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString()?.trim()
    }
}

/** Parses pasted content: base64 / links / JSON → a list of links or an error text. */
private fun parsePayload(text: String): Result<List<String>> =
    runCatching { Links.fromPayload(text) }.mapCatching { l -> l.filter { runCatching { Links.parse(it) }.isSuccess } }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SourceDialog(init: Source, onDismiss: () -> Unit, onSave: (Source) -> Unit) {
    val readClip = clipboardReader()
    var name by remember { mutableStateOf(init.name) }
    var inline by remember { mutableStateOf(init.content != null) }
    var url by remember { mutableStateOf(init.url) }
    var content by remember { mutableStateOf(init.content.orEmpty()) }
    var ua by remember { mutableStateOf(init.userAgent) }
    var sendHwid by remember { mutableStateOf(init.sendHwid) }
    var hwid by remember { mutableStateOf(init.hwid) }
    val hwidValid = !sendHwid || (hwid.isNotBlank() && hwid.length <= 256 && hwid.all { it.code in 33..126 })
    val parsed = remember(content) { if (content.isBlank()) null else parsePayload(content) }
    val valid = name.isNotBlank() && if (inline) parsed?.getOrNull()?.isNotEmpty() == true
        else (url.startsWith("https://") || url.startsWith("http://")) && hwidValid
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(tr(if (init.name.isEmpty()) R.string.dlg_new_source else R.string.dlg_source)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(name, { name = it }, label = { Text(tr(R.string.field_name)) }, singleLine = true)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = !inline, onClick = { inline = false }, label = { Text(tr(R.string.chip_by_url)) })
                    FilterChip(selected = inline, onClick = { inline = true }, label = { Text(tr(R.string.chip_paste)) })
                }
                if (!inline) {
                    OutlinedTextField(url, { url = it.trim() }, label = { Text(tr(R.string.field_url)) }, singleLine = true)
                    if (url.startsWith("http://") && !url.startsWith("http://127.") && !url.startsWith("http://localhost"))
                        Text(tr(R.string.warn_http), fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.error)
                    OutlinedTextField(ua, { ua = it }, label = { Text("User-Agent") }, singleLine = true)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(DEFAULT_UA, "Streisand", "Happ/3.6.0", "Happ/4.12.0/Android", "INCY/1.0.0/android Dalvik/2.1.0", "v2rayN/7.10.0").forEach { u ->
                            FilterChip(selected = ua == u, onClick = { ua = u }, label = { Text(u, fontSize = 12.sp) })
                        }
                    }
                    Text(tr(R.string.hint_user_agent_edit),
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.outline)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(tr(R.string.hwid_enable), Modifier.weight(1f))
                        Switch(sendHwid, { enabled ->
                            sendHwid = enabled
                            if (enabled && hwid.isBlank()) hwid = java.util.UUID.randomUUID().toString()
                        })
                    }
                    if (sendHwid || hwid.isNotEmpty()) {
                        OutlinedTextField(hwid, { hwid = it.trim() }, label = { Text("HWID") },
                            singleLine = true, isError = !hwidValid)
                        TextButton({ hwid = java.util.UUID.randomUUID().toString() }) { Text(tr(R.string.hwid_generate)) }
                    }
                    Text(tr(R.string.hwid_hint), fontSize = 12.sp, color = MaterialTheme.colorScheme.outline)
                    Text(tr(R.string.hint_streisand),
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.outline)
                } else {
                    OutlinedTextField(content, { content = it.trim() }, label = { Text(tr(R.string.field_payload)) }, maxLines = 6)
                    TextButton({ readClip()?.let { content = it } }) { Text(tr(R.string.btn_paste_clip)) }
                    parsed?.let { p ->
                        Text(p.fold({ tr(R.string.parsed_servers, it.size) }, { "✗ ${it.message}" }), fontSize = 12.sp,
                            color = if (p.getOrNull()?.isNotEmpty() == true) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                    }
                    Text(tr(R.string.hint_pasted),
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.outline)
                }
            }
        },
        confirmButton = {
            TextButton({
                onSave(init.copy(name = name.trim(), url = if (inline) "" else url,
                    userAgent = ua.trim().ifEmpty { DEFAULT_UA }, content = if (inline) content else null,
                    sendHwid = sendHwid, hwid = hwid))
            }, enabled = valid) { Text(tr(R.string.btn_save)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(tr(R.string.btn_cancel)) } })
}

// ============================================================= Own servers

@Composable
fun StaticsScreen(vm: AppViewModel) {
    val cfg by vm.config.collectAsStateWithLifecycle()
    var edit by remember { mutableStateOf<Pair<Int, StaticEntry>?>(null) }
    var deleting by remember { mutableStateOf<Pair<Int, StaticEntry>?>(null) }
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            Text(tr(R.string.statics_hint), pad, fontSize = 13.sp,
                color = MaterialTheme.colorScheme.outline)
            cfg.statics.forEachIndexed { i, s ->
                Card(pad.fillMaxWidth()) {
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(Links.nameOf(s.link).ifEmpty { tr(R.string.no_name) }, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            val active = Group.forStatics(cfg.engine)
                            Text(s.link.substringBefore("://") + " · " + s.groups.joinToString(", ") {
                                if (it in active) it.title(cfg.engine.homeCode()) else "${it.key}?"
                            }, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        Switch(s.enabled, { v -> vm.update { c -> c.copy(statics = c.statics.mapIndexed { j, x -> if (j == i) x.copy(enabled = v) else x }) } })
                        IconButton({ edit = i to s }) { Icon(Icons.Filled.Edit, tr(R.string.cd_edit)) }
                        IconButton({ deleting = i to s }) { Icon(Icons.Filled.Delete, tr(R.string.cd_delete)) }
                    }
                }
            }
            Spacer(Modifier.height(80.dp))
        }
        FloatingActionButton({ edit = -1 to StaticEntry("") }, Modifier.align(Alignment.BottomEnd).padding(16.dp)) { Icon(Icons.Filled.Add, tr(R.string.cd_add)) }
    }
    deleting?.let { (i, e) ->
        AlertDialog(onDismissRequest = { deleting = null },
            title = { Text(tr(R.string.dlg_delete_set, Links.nameOf(e.link).ifEmpty { tr(R.string.no_name) })) },
            confirmButton = { TextButton({
                vm.update { c -> c.copy(statics = c.statics.filterIndexed { j, x -> !(j == i && x == e) }) }
                deleting = null
            }) { Text(tr(R.string.btn_delete)) } },
            dismissButton = { TextButton({ deleting = null }) { Text(tr(R.string.btn_cancel)) } })
    }
    edit?.let { (idx, e) ->
        StaticDialog(e, Group.forStatics(cfg.engine), cfg.engine.homeCode(), onDismiss = { edit = null }) { list ->
            vm.update { c ->
                c.copy(statics = if (idx < 0) {
                    val have = c.statics.map { it.link.trim() }.toSet()
                    c.statics + list.filter { it.link.trim() !in have }          // no duplicates
                } else c.statics.mapIndexed { j, x -> if (j == idx) list.first() else x })
            }
            edit = null
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StaticDialog(init: StaticEntry, lists: List<Group>, homeCountry: String, onDismiss: () -> Unit, onSave: (List<StaticEntry>) -> Unit) {
    val readClip = clipboardReader()
    var text by remember { mutableStateOf(init.link) }
    var groups by remember { mutableStateOf(init.groups) }
    val editing = init.link.isNotEmpty()
    val parsed = remember(text) { if (text.isBlank()) null else parsePayload(text) }
    val links = parsed?.getOrNull().orEmpty()
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(tr(if (editing) R.string.dlg_static else R.string.dlg_statics)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(text, { text = it.trim() },
                    label = { Text(tr(if (editing) R.string.field_link else R.string.field_links)) }, maxLines = 6)
                TextButton({ readClip()?.let { text = it } }) { Text(tr(R.string.btn_paste_clip)) }
                parsed?.let { p ->
                    val msg = p.fold({ l ->
                        when (l.size) {
                            0 -> tr(R.string.parsed_none)
                            1 -> "✓ " + Links.parse(l[0]).let { "${it.name.ifEmpty { tr(R.string.no_name) }} — ${it.host}:${it.port}" }
                            else -> tr(if (editing) R.string.parsed_many_edit else R.string.parsed_servers, l.size)
                        }
                    }, { "✗ ${it.message}" })
                    Text(msg, fontSize = 12.sp, color = if (links.isNotEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
                }
                Spacer(Modifier.height(6.dp))
                Text(tr(R.string.statics_lists), fontSize = 13.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (lists + init.groups.filter { it !in lists }).forEach { g ->
                        FilterChip(selected = g in groups, onClick = { groups = if (g in groups) groups - g else groups + g },
                            label = { Text(if (g in lists) g.title(homeCountry) else tr(R.string.chip_not_in_settings, g.key)) })
                    }
                }
                if (Group.ROUTED in groups) Text(tr(R.string.hint_routed),
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.outline)
            }
        },
        confirmButton = {
            TextButton({
                val l = if (editing) links.take(1) else links
                onSave(l.map { StaticEntry(it, groups, init.enabled) })
            }, enabled = links.isNotEmpty() && groups.isNotEmpty()) { Text(if (!editing && links.size > 1) tr(R.string.btn_add_n, links.size) else tr(R.string.btn_save)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(tr(R.string.btn_cancel)) } })
}

// ============================================================= Settings

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(vm: AppViewModel) {
    val ctx = LocalContext.current
    val cfg by vm.config.collectAsStateWithLifecycle()
    // Switches and chips on this screen apply at once; text fields wait for Save. The draft used to be
    // rebuilt from every settings change, so flipping a switch silently threw away what had been typed.
    // Now it lives in the ViewModel (it survives switching tabs) and is dropped only when the saved
    // values it started from change underneath it.
    val saved = Draft.of(cfg)
    val d = vm.settingsDraft.value?.takeIf { it.first == saved }?.second ?: saved
    fun set(n: Draft) { vm.settingsDraft.value = saved to n }
    val dirty = d != saved

    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Section(tr(R.string.sec_autocheck)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(0, 1, 3, 6, 12, 24).forEach { h ->
                    FilterChip(selected = cfg.scheduleHours == h, onClick = { vm.update { it.copy(scheduleHours = h) } },
                        label = { Text(if (h == 0) tr(R.string.sched_off) else tr(R.string.sched_hours, h)) })
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr(R.string.set_wifi_check), Modifier.weight(1f))
                Switch(cfg.wifiLossCheck, { v -> vm.update { it.copy(wifiLossCheck = v) } })
            }
            NumField(tr(R.string.set_wifi_delay), d.wifiDelay) { set(d.copy(wifiDelay = it)) }
            Text(tr(R.string.set_wifi_hint), fontSize = 12.sp, color = MaterialTheme.colorScheme.outline)
        }

        Section(tr(R.string.sec_server)) {
            NumField(tr(R.string.set_port), d.port) { set(d.copy(port = it)) }
            // like changing the key, saving with a different port breaks the addresses already added
            val portDraft = d.port.toIntOrNull()
            if (portDraft != null && portDraft != cfg.serverPort)
                Text("⚠ " + tr(R.string.port_change_hint), fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
            Text(tr(R.string.set_key_hint), fontSize = 12.sp, color = MaterialTheme.colorScheme.outline)
            var confirm by remember { mutableStateOf(false) }
            OutlinedButton({ confirm = true }) { Text(tr(R.string.btn_change_key)) }
            if (confirm) AlertDialog(onDismissRequest = { confirm = false },
                title = { Text(tr(R.string.dlg_change_key)) },
                text = { Text(tr(R.string.dlg_change_key_text)) },
                confirmButton = { TextButton({ vm.rotateToken(); confirm = false; ctx.toast(ctx.getString(R.string.toast_key_changed)) }) { Text(tr(R.string.btn_change)) } },
                dismissButton = { TextButton({ confirm = false }) { Text(tr(R.string.btn_cancel)) } })
        }

        Section(tr(R.string.sec_exclude)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PROTOCOLS.forEach { (key, title) ->
                    val off = key in cfg.engine.excludeProtocols
                    FilterChip(selected = off, label = { Text(title) }, onClick = {
                        vm.update { c -> c.copy(engine = c.engine.copy(
                            excludeProtocols = if (off) c.engine.excludeProtocols - key else c.engine.excludeProtocols + key)) }
                    })
                }
            }
            Text(tr(R.string.exclude_hint),
                fontSize = 12.sp, color = MaterialTheme.colorScheme.outline)
        }

        Section(tr(R.string.sec_groups)) {
            OutlinedTextField(d.template, { set(d.copy(template = it)) }, label = { Text(tr(R.string.set_template)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Text(tr(R.string.set_template_hint),
                fontSize = 12.sp, color = MaterialTheme.colorScheme.outline)
            OutlinedTextField(d.home, { set(d.copy(home = it.uppercase().filter { c -> c in 'A'..'Z' }.take(2))) },
                label = { Text(tr(R.string.set_home)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Text(tr(R.string.set_countries_hint), fontSize = 13.sp)
            Row {
                listOf(0, 1, 2).forEach { i ->
                    OutlinedTextField(d.subsets[i], { v -> set(d.copy(subsets = d.subsets.toMutableList().also { it[i] = v.uppercase().filter(Char::isLetter).take(2) })) },
                        label = { Text(tr(R.string.set_country_n, i + 1)) }, singleLine = true, modifier = Modifier.weight(1f))
                    if (i < 2) Spacer(Modifier.width(8.dp))
                }
            }
            Text(tr(R.string.set_country_file_hint),
                fontSize = 12.sp, color = MaterialTheme.colorScheme.outline)
        }

        Section(tr(R.string.sec_check)) {
            NumField(tr(R.string.set_workers), d.workers) { set(d.copy(workers = it)) }
            NumField(tr(R.string.set_timeout), d.timeout) { set(d.copy(timeout = it)) }
            OutlinedTextField(d.exit, { set(d.copy(exit = it)) }, label = { Text(tr(R.string.set_exit_urls)) }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(d.geo, { set(d.copy(geo = it)) }, label = { Text(tr(R.string.set_geo_urls)) }, modifier = Modifier.fillMaxWidth())
            Text(tr(R.string.set_exit_hint),
                fontSize = 12.sp, color = MaterialTheme.colorScheme.outline)
            OutlinedTextField(d.cidr, { set(d.copy(cidr = it.trim())) }, label = { Text(tr(R.string.set_cidr)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Text(tr(R.string.set_cidr_hint), fontSize = 12.sp, color = MaterialTheme.colorScheme.outline)
        }

        Section(tr(R.string.sec_background)) {
            val pm = ctx.getSystemService(PowerManager::class.java)
            val ignoring = pm.isIgnoringBatteryOptimizations(ctx.packageName)
            Text(tr(if (ignoring) R.string.battery_ok else R.string.battery_hint), fontSize = 13.sp)
            if (!ignoring) OutlinedButton({
                ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}")))
            }) { Text(tr(R.string.btn_battery)) }
        }

        BackupSection(vm)

        Section("Tasker") {
            OutlinedTextField(d.taskerKey, { set(d.copy(taskerKey = it.trim())) }, label = { Text(tr(R.string.tasker_key)) },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            Text(tr(R.string.tasker_key_hint),
                fontSize = 12.sp, color = MaterialTheme.colorScheme.outline)
            if (cfg.taskerKey.isEmpty()) Text("⚠ " + tr(R.string.tasker_key_empty_warn), fontSize = 13.sp, color = MaterialTheme.colorScheme.error)
            if (d.taskerKey.isEmpty()) OutlinedButton({ set(d.copy(taskerKey = com.samas.subsplit.newToken())) }) { Text(tr(R.string.btn_generate_key)) }
            Text(tr(R.string.tasker_intent, if (cfg.taskerKey.isNotEmpty()) tr(R.string.tasker_extra_key) else ""), fontSize = 13.sp)
            listOf("com.samas.subsplit.action.RUN — " + tr(R.string.tasker_run), "com.samas.subsplit.action.SERVER_START", "com.samas.subsplit.action.SERVER_STOP").forEach {
                Text(it, fontFamily = FontFamily.Monospace, fontSize = 11.sp, modifier = Modifier.clickable { ctx.copy("action", it.substringBefore(' ')) })
            }
            Spacer(Modifier.height(4.dp))
            Text(tr(R.string.tasker_done),
                fontSize = 13.sp)
        }
        AboutSection()
        // room for the save bar, so it never covers the last field
        Spacer(Modifier.height(if (dirty) 96.dp else 16.dp))
    }

    // Pinned to the bottom and shown only while something is unsaved: the old Save button sat in the
    // middle of the page, below some fields and above others (the Tasker key was easy to type and lose).
    if (dirty) androidx.compose.material3.Surface(Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
        tonalElevation = 3.dp, shadowElevation = 6.dp) {
        Row(pad, verticalAlignment = Alignment.CenterVertically) {
            Text(tr(R.string.settings_unsaved), Modifier.weight(1f), fontSize = 13.sp)
            OutlinedButton({ vm.settingsDraft.value = null }) { Text(tr(R.string.btn_revert)) }
            Spacer(Modifier.width(8.dp))
            Button({ vm.update { d.apply(it) }; vm.settingsDraft.value = null; ctx.toast(ctx.getString(R.string.toast_saved)) },
                enabled = Group.isValidCountry(d.home)) { Text(tr(R.string.btn_save)) }
        }
    }
    }
}

internal data class Draft(val wifiDelay: String, val port: String, val template: String, val home: String, val subsets: List<String>,
                         val workers: String, val timeout: String, val geo: String, val exit: String, val cidr: String,
                         val taskerKey: String) {
    fun apply(c: AppConfig): AppConfig = c.copy(
        wifiLossDelayMin = wifiDelay.toIntOrNull()?.coerceIn(0, 120) ?: c.wifiLossDelayMin,
        serverPort = port.toIntOrNull()?.coerceIn(1024, 65535) ?: c.serverPort,
        engine = c.engine.copy(
            nameTemplate = template.ifBlank { c.engine.nameTemplate },
            homeCountry = home.ifBlank { c.engine.homeCountry },
            subsetCountries = subsets.map { it.trim().uppercase() }.filter { it.isNotEmpty() },
            workers = workers.toIntOrNull()?.coerceIn(1, 64) ?: c.engine.workers,
            probeTimeoutSec = timeout.toIntOrNull()?.coerceIn(2, 60) ?: c.engine.probeTimeoutSec,
            geoUrls = geo.lines().map { it.trim() }.filter { it.startsWith("http") }.ifEmpty { c.engine.geoUrls },
            exitUrls = exit.lines().map { it.trim() }.filter { it.startsWith("http") }.ifEmpty { c.engine.exitUrls },
            entryCidrUrl = cidr.ifBlank { c.engine.entryCidrUrl }),
        taskerKey = taskerKey)

    companion object {
        fun of(c: AppConfig) = Draft(c.wifiLossDelayMin.toString(), c.serverPort.toString(), c.engine.nameTemplate,
            c.engine.homeCode(), (c.engine.subsetCountries + List(3) { "" }).take(3), c.engine.workers.toString(), c.engine.probeTimeoutSec.toString(),
            c.engine.geoUrls.joinToString("\n"), c.engine.exitUrls.joinToString("\n"), c.engine.entryCidrUrl, c.taskerKey)
    }
}

@Composable
private fun NumField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(value, { onChange(it.filter(Char::isDigit).take(5)) }, label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
}

// ============================================================= Backup

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BackupSection(vm: AppViewModel) {
    val ctx = LocalContext.current
    var exportPass by remember { mutableStateOf<String?>(null) }      // null means the dialog is closed
    var pendingExport by remember { mutableStateOf<String?>(null) }   // the password chosen for the export
    var restoreText by remember { mutableStateOf<String?>(null) }     // the file is encrypted, so the password is asked for
    var restorePass by remember { mutableStateOf("") }
    var exportRepeat by remember { mutableStateOf("") }
    // A backup is applied only after the person has seen what it holds: it replaces everything.
    var pendingRestore by remember { mutableStateOf<AppConfig?>(null) }

    val createDoc = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) vm.exportBackup(uri, pendingExport).fold({ ctx.toast(ctx.getString(R.string.toast_backup_saved)) }, { ctx.toast(ctx.getString(R.string.result_error, it.message)) })
        pendingExport = null
    }
    fun restore(text: String, pass: String?) {
        vm.previewBackup(text, pass).fold({ pendingRestore = it; restoreText = null; restorePass = "" }, {
            when (it) {
                is com.samas.subsplit.core.Backup.NeedPassword -> restoreText = text
                else -> ctx.toast(ctx.getString(R.string.result_error, it.message))
            }
        })
    }
    val openDoc = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.readBackupFile(uri).fold({ restore(it, null) }, { ctx.toast(ctx.getString(R.string.result_error, it.message)) })
    }

    Section(tr(R.string.sec_backup)) {
        Text(tr(R.string.backup_hint),
            fontSize = 12.sp, color = MaterialTheme.colorScheme.outline)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ exportPass = ""; exportRepeat = "" }) { Text(tr(R.string.btn_backup_save)) }
            OutlinedButton({ openDoc.launch(arrayOf("application/json", "application/octet-stream", "text/plain", "*/*")) }) { Text(tr(R.string.btn_backup_restore)) }
        }
    }

    exportPass?.let { pass ->
        AlertDialog(onDismissRequest = { exportPass = null },
            title = { Text(tr(R.string.dlg_backup_pass)) },
            text = {
                Column {
                    OutlinedTextField(pass, { exportPass = it }, label = { Text(tr(R.string.field_pass_optional)) }, singleLine = true,
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                    // Typed blind and only once, a typo made the backup impossible to open.
                    if (pass.isNotEmpty()) OutlinedTextField(exportRepeat, { exportRepeat = it }, label = { Text(tr(R.string.field_pass_repeat)) },
                        singleLine = true, isError = exportRepeat.isNotEmpty() && exportRepeat != pass,
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                    if (pass.isNotEmpty() && exportRepeat.isNotEmpty() && exportRepeat != pass)
                        Text(tr(R.string.pass_mismatch), fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                    if (pass.isEmpty()) Text("⚠ " + tr(R.string.backup_plain_warn), fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                TextButton(enabled = pass.isEmpty() || exportRepeat == pass, onClick = {
                    pendingExport = pass.ifEmpty { null }; exportPass = null
                    val day = SimpleDateFormat("yyyyMMdd-HHmm", Locale.ROOT).format(Date())
                    createDoc.launch("subsplit-$day.json")
                }) { Text(tr(R.string.btn_choose_file)) }
            },
            dismissButton = { TextButton({ exportPass = null }) { Text(tr(R.string.btn_cancel)) } })
    }

    restoreText?.let { text ->
        AlertDialog(onDismissRequest = { restoreText = null; restorePass = "" },
            title = { Text(tr(R.string.dlg_backup_encrypted)) },
            text = {
                Column {
                    OutlinedTextField(restorePass, { restorePass = it }, label = { Text(tr(R.string.field_password)) }, singleLine = true,
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                    Text(tr(R.string.backup_replace_warn), fontSize = 12.sp, color = MaterialTheme.colorScheme.outline)
                }
            },
            confirmButton = { TextButton({ restore(text, restorePass) }, enabled = restorePass.isNotEmpty()) { Text(tr(R.string.btn_restore)) } },
            dismissButton = { TextButton({ restoreText = null; restorePass = "" }) { Text(tr(R.string.btn_cancel)) } })
    }

    pendingRestore?.let { restored ->
        AlertDialog(onDismissRequest = { pendingRestore = null },
            title = { Text(tr(R.string.dlg_restore_confirm)) },
            text = {
                Column {
                    Text(tr(R.string.restore_summary, restored.sources.size, restored.statics.size))
                    // applyBackup takes the server key from the backup when it has one, so the address changes
                    if (restored.serverToken.length >= 16)
                        Text("⚠ " + tr(R.string.restore_token_warn), fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = { TextButton({
                pendingRestore = null
                vm.applyBackup(restored).fold({ ctx.toast(ctx.getString(R.string.toast_restored)) },
                    { ctx.toast(ctx.getString(R.string.result_error, it.message)) })
            }) { Text(tr(R.string.btn_restore)) } },
            dismissButton = { TextButton({ pendingRestore = null }) { Text(tr(R.string.btn_cancel)) } })
    }
}


// ============================================================= About

private const val URL_XRAY = "https://github.com/XTLS/Xray-core"
private const val LICENSE_MIT = """MIT License

Copyright (c) 2026 samas

Permission is hereby granted, free of charge, to any person obtaining a copy of this software and associated documentation files (the "Software"), to deal in the Software without restriction, including without limitation the rights to use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the Software, and to permit persons to whom the Software is furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE."""

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AboutSection() {
    val ctx = LocalContext.current
    var showLicense by remember { mutableStateOf(false) }
    val version = remember { runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "?" }
    Section(tr(R.string.sec_about)) {
        Text("Subsplit $version", style = MaterialTheme.typography.titleSmall)
        Text(tr(R.string.about_text))
        Text(tr(R.string.about_copyright), color = MaterialTheme.colorScheme.outline)
        Text(tr(R.string.about_components), style = MaterialTheme.typography.titleSmall)
        Text(tr(R.string.about_components_text, URL_XRAY))
        Text(tr(R.string.about_geo), style = MaterialTheme.typography.titleSmall)
        Text(tr(R.string.about_geo_text))
        Text(tr(R.string.about_disclaimer),
            fontSize = 12.sp, color = MaterialTheme.colorScheme.outline)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton({ showLicense = true }) { Text(tr(R.string.btn_license)) }
            OutlinedButton({
                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(URL_XRAY))) }.onFailure { ctx.copy(ctx.getString(R.string.clip_link), URL_XRAY) }
            }) { Text(tr(R.string.btn_xray_source)) }
            OutlinedButton({
                runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(com.samas.subsplit.core.ServiceCatalog.GEO_SOURCE_URL))) }
                    .onFailure { ctx.copy(ctx.getString(R.string.clip_link), com.samas.subsplit.core.ServiceCatalog.GEO_SOURCE_URL) }
            }) { Text(tr(R.string.btn_geofiles)) }
        }
    }
    if (showLicense) AlertDialog(onDismissRequest = { showLicense = false }, title = { Text(tr(R.string.dlg_license)) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { Text(LICENSE_MIT, fontSize = 12.sp) } },
        confirmButton = { TextButton({ showLicense = false }) { Text(tr(R.string.btn_close)) } })
}
