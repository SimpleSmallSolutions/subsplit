package com.samas.subsplit.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.samas.subsplit.AppConfig
import com.samas.subsplit.R
import com.samas.subsplit.core.Group
import com.samas.subsplit.core.Msg
import com.samas.subsplit.core.RoutedBuilder
import com.samas.subsplit.core.RuleItem
import com.samas.subsplit.core.RuleSet
import com.samas.subsplit.core.Rules
import com.samas.subsplit.core.ServiceCatalog
import androidx.compose.material3.Checkbox
import androidx.compose.foundation.clickable
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Tags offered as an outbound: proxy/direct/block and the Subsplit groups (their own servers become the outbounds). */
private fun tagOptions(cfg: AppConfig): List<String> = (Rules.BUILTIN + Group.forStatics(cfg.engine).map { it.key }).distinct()

private fun splitList(t: String): List<String> = t.split('\n', ',').map { it.trim() }.filter { it.isNotEmpty() }

@Composable
private fun summary(r: RuleItem): String = listOfNotNull("→ ${r.outboundTag}",
    r.domain.size.takeIf { it > 0 }?.let { tr(R.string.sum_domains, it) }, r.ip.size.takeIf { it > 0 }?.let { "IP $it" },
    r.port.ifBlank { null }?.let { tr(R.string.sum_port, it) }, r.network.ifBlank { null },
    r.protocol.takeIf { it.isNotEmpty() }?.joinToString("/"), r.process.size.takeIf { it > 0 }?.let { tr(R.string.sum_apps, it) })
    .joinToString(" · ")

// ============================================================= screen

@Composable
fun RulesScreen(vm: AppViewModel) {
    val ctx = LocalContext.current
    val readClip = clipboardReader()
    val cfg by vm.config.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<RuleSet?>(null) }
    var deleting by remember { mutableStateOf<RuleSet?>(null) }

    editing?.let { set ->
        RuleSetEditor(set, tagOptions(cfg), onClose = { editing = null }) { saved ->
            vm.update { c ->
                val l = c.engine.ruleSets
                c.copy(engine = c.engine.copy(ruleSets = if (l.any { it.id == saved.id }) l.map { if (it.id == saved.id) saved else it } else l + saved))
            }
            editing = null; ctx.toast(ctx.getString(R.string.toast_set_saved))
        }
        return
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        RoutedSection(vm, cfg)
        ListRulesSection(vm, cfg)
        TemplateSection(vm, cfg)
        Section(tr(R.string.sec_rule_sets)) {
            Text(tr(R.string.rule_sets_hint),
                fontSize = 12.sp, color = MaterialTheme.colorScheme.outline)
            cfg.engine.ruleSets.forEach { s ->
                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    val used = listOfNotNull(if (s.id == cfg.engine.routedRuleSetId) "routed" else null) +
                        cfg.engine.listRuleSets.filterValues { it == s.id }.keys
                    Text(s.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(tr(R.string.set_summary, s.rules.size, s.rules.count { it.enabled }, s.finalOutbound.ifEmpty { "proxy" }) +
                        if (used.isNotEmpty()) " · " + tr(R.string.set_used_for, used.joinToString(", ")) else "", fontSize = 12.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton({ editing = s }) { Text(tr(R.string.btn_edit)) }
                        TextButton({ ctx.copy(ctx.getString(R.string.clip_rules, s.name), Rules.toV2rayNg(s.rules)) }) { Text(tr(R.string.btn_to_clipboard)) }
                        TextButton({ deleting = s }) { Text(tr(R.string.btn_delete), color = MaterialTheme.colorScheme.error) }
                    }
                }
                HorizontalDivider()
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                Button({ editing = RuleSet() }) { Text(tr(R.string.btn_new)) }
                OutlinedButton({
                    runCatching { Rules.ruDefault() }.fold({ editing = it },
                        { ctx.toast(ctx.getString(R.string.err_preset_load, "ru_default")) })
                }) { Text(tr(R.string.btn_add_preset, "ru_default")) }
                OutlinedButton({
                    val t = readClip()
                    runCatching { Rules.parseV2rayNg(t.orEmpty()) }.fold({ rules ->
                        val day = SimpleDateFormat("d MMM HH:mm", Locale.getDefault()).format(Date())
                        editing = RuleSet(name = ctx.getString(R.string.set_from_v2rayng, day), rules = rules)
                    }, { ctx.toast(ctx.getString(R.string.toast_clipboard, it.message)) })
                }) { Text(tr(R.string.btn_from_clipboard)) }
            }
        }
        Spacer(Modifier.height(16.dp))
    }

    deleting?.let { s ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text(tr(R.string.dlg_delete_set, s.name)) },
            text = { Text(tr(if (s.id == cfg.engine.routedRuleSetId) R.string.delete_set_routed else R.string.delete_set_plain)) },
            confirmButton = { TextButton({
                vm.update { c -> c.copy(engine = c.engine.copy(ruleSets = c.engine.ruleSets.filter { it.id != s.id },
                    routedRuleSetId = if (c.engine.routedRuleSetId == s.id) "" else c.engine.routedRuleSetId,
                    listRuleSets = c.engine.listRuleSets.filterValues { it != s.id })) }
                deleting = null
            }) { Text(tr(R.string.btn_delete)) } },
            dismissButton = { TextButton({ deleting = null }) { Text(tr(R.string.btn_cancel)) } })
    }
}

// ============================================================= routed

/** Buttons of the routed list: address, add to v2rayNG, copy the JSON. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RoutedButtons(vm: AppViewModel) {
    val ctx = LocalContext.current
    val cfg by vm.config.collectAsStateWithLifecycle()
    val url = cfg.serverBase + Group.ROUTED.file
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedButton({ ctx.copy(ctx.getString(R.string.clip_url, "routed"), url) }) { Text(tr(R.string.btn_address)) }
        OutlinedButton({ ctx.addToV2rayNg(url, "Subsplit routed") }) { Text(tr(R.string.btn_to_v2rayng)) }
        OutlinedButton({
            vm.routedJson()?.let { ctx.copy(ctx.getString(R.string.clip_profiles), it) } ?: ctx.toast(ctx.getString(R.string.toast_not_built))
        }) { Text("JSON") }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RoutedSection(vm: AppViewModel, cfg: AppConfig) {
    val info by vm.routed.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.rebuildRouted() }
    val servers = cfg.statics.filter { it.enabled && Group.ROUTED in it.groups }
    Section(tr(R.string.sec_routed)) {
        Text(tr(R.string.routed_count, servers.size) + if (servers.isEmpty()) " — " + tr(R.string.routed_add_hint) else "",
            fontSize = 13.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr(R.string.routed_combined), Modifier.weight(1f), fontSize = 13.sp)
            Switch(cfg.engine.routedCombinedProfile, onCheckedChange = { enabled ->
                vm.update { it.copy(engine = it.engine.copy(routedCombinedProfile = enabled)) }
            })
        }
        Text(tr(R.string.routed_combined_hint), fontSize = 12.sp, color = MaterialTheme.colorScheme.outline)
        Text(tr(R.string.label_rule_set), fontSize = 13.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(selected = cfg.engine.routedRuleSetId.isEmpty(), label = { Text(tr(R.string.chip_none)) },
                onClick = { vm.update { it.copy(engine = it.engine.copy(routedRuleSetId = "")) } })
            cfg.engine.ruleSets.forEach { s ->
                FilterChip(selected = cfg.engine.routedRuleSetId == s.id, label = { Text(s.name) },
                    onClick = { vm.update { it.copy(engine = it.engine.copy(routedRuleSetId = s.id)) } })
            }
        }
        info?.let { i ->
            if (i.error != null) Text(i.error, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
            else if (i.count > 0) Text(tr(R.string.routed_built, i.count), fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
            i.warnings.take(6).forEach { Text("• $it", fontSize = 12.sp, color = MaterialTheme.colorScheme.tertiary) }
        }
        RoutedButtons(vm)
        Text(tr(R.string.routed_help),
            fontSize = 12.sp, color = MaterialTheme.colorScheme.outline)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ListRulesSection(vm: AppViewModel, cfg: AppConfig) {
    val info by vm.listRouted.collectAsStateWithLifecycle()
    Section(tr(R.string.sec_list_rules)) {
        Text(tr(R.string.list_rules_help, RoutedBuilder.LIST_LIMIT), fontSize = 12.sp, color = MaterialTheme.colorScheme.outline)
        if (cfg.engine.ruleSets.isEmpty()) Text(tr(R.string.list_rules_need_set), fontSize = 13.sp)
        else Group.all(cfg.engine).forEach { g ->
            val cur = cfg.engine.listRuleSets[g.key].takeIf { id -> cfg.engine.ruleSets.any { it.id == id } }
            Text(g.title(cfg.engine.homeCode()), fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(selected = cur == null, label = { Text(tr(R.string.chip_none)) },
                    onClick = { vm.update { it.copy(engine = it.engine.copy(listRuleSets = it.engine.listRuleSets - g.key)) } })
                cfg.engine.ruleSets.forEach { s ->
                    FilterChip(selected = cur == s.id, label = { Text(s.name) },
                        onClick = { vm.update { it.copy(engine = it.engine.copy(listRuleSets = it.engine.listRuleSets + (g.key to s.id))) } })
                }
            }
            if (cur != null) info[g.key]?.let { i ->
                if (i.error != null) Text(i.error, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                else Text(tr(R.string.list_built, g.routedFile, i.count), fontSize = 12.sp, color = MaterialTheme.colorScheme.primary)
                i.warnings.take(3).forEach { Text("• $it", fontSize = 12.sp, color = MaterialTheme.colorScheme.tertiary) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TemplateSection(vm: AppViewModel, cfg: AppConfig) {
    val ctx = LocalContext.current
    val readClip = clipboardReader()
    var edit by remember { mutableStateOf<String?>(null) }
    val custom = cfg.engine.routedTemplate.isNotBlank()
    Section(tr(R.string.sec_template)) {
        Text(if (custom) tr(R.string.tmpl_custom, cfg.engine.routedTemplate.length) else tr(R.string.tmpl_builtin),
            fontSize = 13.sp)
        Text(tr(R.string.tmpl_help),
            fontSize = 12.sp, color = MaterialTheme.colorScheme.outline)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton({
                runCatching { RoutedBuilder.sanitizeTemplate(readClip().orEmpty()) }.fold({ t ->
                    vm.update { it.copy(engine = it.engine.copy(routedTemplate = t)) }; ctx.toast(ctx.getString(R.string.toast_tmpl_saved))
                }, { ctx.toast(ctx.getString(R.string.toast_clipboard, it.message)) })
            }) { Text(tr(R.string.btn_from_v2rayng)) }
            OutlinedButton({ edit = cfg.engine.routedTemplate.ifBlank { RoutedBuilder.DEFAULT_TEMPLATE } }) { Text(tr(R.string.btn_tmpl_edit)) }
            if (custom) TextButton({ vm.update { it.copy(engine = it.engine.copy(routedTemplate = "")) } }) { Text(tr(R.string.btn_builtin)) }
        }
    }
    edit?.let { text ->
        val err = remember(text) { runCatching { JSONObject(text) }.exceptionOrNull()?.message }
        val noMarker = err == null && !text.contains("\"${RoutedBuilder.MARKER_KEY}\"")
        AlertDialog(onDismissRequest = { edit = null }, title = { Text(tr(R.string.dlg_template)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    OutlinedTextField(text, { edit = it }, modifier = Modifier.fillMaxWidth(), minLines = 8, maxLines = 24,
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                    if (err != null) Text("✗ $err", fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                    if (noMarker) Text(tr(R.string.tmpl_no_marker),
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.tertiary)
                }
            },
            confirmButton = { TextButton({
                vm.update { it.copy(engine = it.engine.copy(routedTemplate = if (text.trim() == RoutedBuilder.DEFAULT_TEMPLATE.trim()) "" else text)) }
                edit = null
            }, enabled = err == null) { Text(tr(R.string.btn_save)) } },
            dismissButton = { TextButton({ edit = null }) { Text(tr(R.string.btn_cancel)) } })
    }
}

// ============================================================= rule set editor

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RuleSetEditor(init: RuleSet, tags: List<String>, onClose: () -> Unit, onSave: (RuleSet) -> Unit) {
    val ctx = LocalContext.current
    val readClip = clipboardReader()
    var name by remember { mutableStateOf(init.name) }
    var fin by remember { mutableStateOf(init.finalOutbound) }
    var rules by remember { mutableStateOf(init.rules) }
    var editIdx by remember { mutableStateOf<Int?>(null) }       // -1 means a new rule
    var confirmExit by remember { mutableStateOf(false) }
    var catalog by remember { mutableStateOf(false) }
    var newDraft by remember { mutableStateOf<RuleItem?>(null) }      // a rule from the catalog that has not been added yet
    val unnamed = Msg.t("ruleset.unnamed")
    val draft = RuleSet(init.id, name.trim().ifEmpty { unnamed }, rules, fin)
    val changed = draft != init.copy(name = init.name.trim().ifEmpty { unnamed })
    BackHandler { if (changed) confirmExit = true else onClose() }

    fun move(i: Int, d: Int) {
        val j = i + d
        if (j in rules.indices) rules = rules.toMutableList().also { val t = it[i]; it[i] = it[j]; it[j] = t }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Section(tr(R.string.sec_rule_set)) {
            OutlinedTextField(name, { name = it }, label = { Text(tr(R.string.field_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Text(tr(R.string.label_final), fontSize = 13.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (listOf("") + tags.filter { it != Rules.PROXY }).forEach { t ->
                    FilterChip(selected = fin == t, onClick = { fin = t }, label = { Text(t.ifEmpty { "proxy" }) })
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                Button({ onSave(draft) }) { Text(tr(R.string.btn_save)) }
                OutlinedButton({ if (changed) confirmExit = true else onClose() }) { Text(tr(R.string.btn_close)) }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton({ ctx.copy(ctx.getString(R.string.clip_rules, name), Rules.toV2rayNg(rules)) }) { Text(tr(R.string.btn_export_clip)) }
                TextButton({
                    runCatching { Rules.parseV2rayNg(readClip().orEmpty()) }
                        .fold({ rules = it; ctx.toast(ctx.getString(R.string.toast_rules_loaded, it.size)) }, { ctx.toast(ctx.getString(R.string.toast_clipboard, it.message)) })
                }) { Text(tr(R.string.btn_replace_clip)) }
            }
        }
        Section(tr(R.string.sec_rules_n, rules.size)) {
            rules.forEachIndexed { i, r ->
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Switch(r.enabled, { v -> rules = rules.toMutableList().also { it[i] = r.copy(enabled = v) } })
                    Column(Modifier.weight(1f).padding(start = 8.dp)) {
                        Text(r.remarks.ifEmpty { tr(R.string.no_name) }, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(summary(r), fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            color = if (r.outboundTag in tags) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error)
                    }
                    IconButton({ move(i, -1) }, Modifier.size(36.dp), enabled = i > 0) { Icon(Icons.Filled.KeyboardArrowUp, tr(R.string.cd_up)) }
                    IconButton({ move(i, 1) }, Modifier.size(36.dp), enabled = i < rules.lastIndex) { Icon(Icons.Filled.KeyboardArrowDown, tr(R.string.cd_down)) }
                    IconButton({ editIdx = i }, Modifier.size(36.dp)) { Icon(Icons.Filled.Edit, tr(R.string.cd_edit)) }
                }
                HorizontalDivider()
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TextButton({ editIdx = -1 }) { Text(tr(R.string.btn_add_rule)) }
                TextButton({ catalog = true }) { Text(tr(R.string.btn_add_catalog)) }
            }
        }
        Spacer(Modifier.height(16.dp))
    }

    if (catalog) ServicePicker(includeSolo = true, onDismiss = { catalog = false }) { sel ->
        catalog = false
        val made = ServiceCatalog.toRules(sel)
        // a single rule is opened straight away to choose the outbound; several are added as they are (outbound proxy)
        if (made.size == 1) { newDraft = made[0]; editIdx = -1 }
        else if (made.isNotEmpty()) { rules = rules + made; ctx.toast(ctx.getString(R.string.toast_rules_added, made.size)) }
    }
    editIdx?.let { idx ->
        RuleDialog(if (idx >= 0) rules[idx] else (newDraft ?: RuleItem()), tags, isNew = idx < 0,
            onDismiss = { editIdx = null; newDraft = null },
            onDelete = { rules = rules.filterIndexed { j, _ -> j != idx }; editIdx = null }) { r ->
            rules = if (idx < 0) rules + r else rules.toMutableList().also { it[idx] = r }
            editIdx = null; newDraft = null
        }
    }
    if (confirmExit) AlertDialog(onDismissRequest = { confirmExit = false }, title = { Text(tr(R.string.dlg_exit_unsaved)) },
        confirmButton = { TextButton({ confirmExit = false; onClose() }) { Text(tr(R.string.btn_leave)) } },
        dismissButton = { TextButton({ confirmExit = false }) { Text(tr(R.string.btn_stay)) } })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RuleDialog(init: RuleItem, tags: List<String>, isNew: Boolean, onDismiss: () -> Unit, onDelete: () -> Unit, onSave: (RuleItem) -> Unit) {
    var remarks by remember { mutableStateOf(init.remarks) }
    var tag by remember { mutableStateOf(init.outboundTag) }
    var domain by remember { mutableStateOf(init.domain.joinToString("\n")) }
    var ip by remember { mutableStateOf(init.ip.joinToString("\n")) }
    var port by remember { mutableStateOf(init.port) }
    var network by remember { mutableStateOf(init.network) }
    var protocol by remember { mutableStateOf(init.protocol.toSet()) }
    var process by remember { mutableStateOf(init.process.joinToString("\n")) }
    var picker by remember { mutableStateOf(false) }
    if (picker) ServicePicker(includeSolo = false, onDismiss = { picker = false }) { sel ->
        picker = false
        domain = (splitList(domain) + sel.flatMap { it.domain }).distinct().joinToString("\n")
        ip = (splitList(ip) + sel.flatMap { it.ip }).distinct().joinToString("\n")
        if (remarks.isBlank()) remarks = sel.joinToString(", ") { it.title }.take(60)
    }
    val r = init.copy(remarks = remarks.trim(), outboundTag = tag.trim().ifEmpty { Rules.PROXY }, domain = splitList(domain), ip = splitList(ip),
        port = port.trim(), network = network, protocol = protocol.toList(), process = splitList(process))
    AlertDialog(onDismissRequest = onDismiss, title = { Text(tr(if (isNew) R.string.dlg_new_rule else R.string.dlg_rule)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(remarks, { remarks = it }, label = { Text(tr(R.string.field_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text(tr(R.string.label_outbound), fontSize = 13.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (tags + listOf(init.outboundTag).filter { it !in tags }).forEach { t ->
                        FilterChip(selected = tag == t, onClick = { tag = t }, label = { Text(t) })
                    }
                }
                OutlinedTextField(tag, { tag = it }, label = { Text(tr(R.string.field_custom_tag)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedButton({ picker = true }) { Text(tr(R.string.btn_add_services)) }
                OutlinedTextField(domain, { domain = it }, label = { Text(tr(R.string.field_domains)) }, minLines = 2, maxLines = 6, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(ip, { ip = it }, label = { Text(tr(R.string.field_ips)) }, minLines = 2, maxLines = 6, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(port, { port = it.filter { c -> c.isDigit() || c == ',' || c == '-' } }, label = { Text(tr(R.string.field_ports)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text(tr(R.string.label_network), fontSize = 13.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("", "tcp", "udp", "tcp,udp").forEach { v ->
                        FilterChip(selected = network == v, onClick = { network = v }, label = { Text(v.ifEmpty { tr(R.string.net_any) }) })
                    }
                }
                Text(tr(R.string.label_protocol), fontSize = 13.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("http", "tls", "quic", "bittorrent").forEach { p ->
                        FilterChip(selected = p in protocol, onClick = { protocol = if (p in protocol) protocol - p else protocol + p }, label = { Text(p) })
                    }
                }
                OutlinedTextField(process, { process = it }, label = { Text(tr(R.string.field_apps)) }, minLines = 2, maxLines = 6, modifier = Modifier.fillMaxWidth())
                Text(tr(R.string.rule_apps_hint), fontSize = 12.sp, color = MaterialTheme.colorScheme.outline)
                if (!r.hasMatcher) Text(tr(R.string.rule_need_matcher), fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
                if (!isNew) TextButton(onDelete) { Text(tr(R.string.btn_delete_rule), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = { TextButton({ onSave(r) }, enabled = r.hasMatcher) { Text(tr(R.string.btn_done)) } },
        dismissButton = { TextButton(onDismiss) { Text(tr(R.string.btn_cancel)) } })
}


// ============================================================= service catalog

/** Picker of ready-made service categories. [includeSolo]: whether to show non-address conditions (protocol, port). */
@Composable
private fun ServicePicker(includeSolo: Boolean, onDismiss: () -> Unit, onPick: (List<ServiceCatalog.Service>) -> Unit) {
    var query by remember { mutableStateOf("") }
    var sel by remember { mutableStateOf(setOf<String>()) }
    val list = ServiceCatalog.all.filter { (includeSolo || !it.solo) &&
        (query.isBlank() || it.title.contains(query.trim(), true) || it.key.contains(query.trim(), true) || it.domain.any { d -> d.contains(query.trim(), true) }) }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(tr(R.string.dlg_catalog)) },
        text = {
            Column {
                OutlinedTextField(query, { query = it }, label = { Text(tr(R.string.field_search)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Column(Modifier.verticalScroll(rememberScrollState()).weight(1f, fill = false)) {
                    list.groupBy { it.group }.forEach { (group, items) ->
                        Text(group, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 10.dp, bottom = 2.dp))
                        items.forEach { s ->
                            Row(Modifier.fillMaxWidth().clickable { sel = if (s.key in sel) sel - s.key else sel + s.key },
                                verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(s.key in sel, { v -> sel = if (v) sel + s.key else sel - s.key })
                                Column(Modifier.weight(1f)) {
                                    Text(s.title, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (s.c4uOnly) Text(tr(R.string.c4u_only), fontSize = 11.sp, color = MaterialTheme.colorScheme.tertiary)
                                }
                            }
                        }
                    }
                    if (list.isEmpty()) Text(tr(R.string.nothing_found), fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                }
                Text(tr(R.string.catalog_geo_hint, ServiceCatalog.GEO_SOURCE), fontSize = 11.sp, color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.padding(top = 6.dp))
            }
        },
        confirmButton = { TextButton({ onPick(ServiceCatalog.all.filter { it.key in sel }) }, enabled = sel.isNotEmpty()) { Text(tr(R.string.btn_add_count, sel.size)) } },
        dismissButton = { TextButton(onDismiss) { Text(tr(R.string.btn_cancel)) } })
}
