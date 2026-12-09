package app.smsorganizer.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.smsorganizer.domain.*
import java.text.DateFormat
import java.util.Date

private val ACTIONS = listOf(
    RuleAction.MOVE_TO_CATEGORY to "Move to list", RuleAction.JUNK to "Junk", RuleAction.BLOCK to "Block", RuleAction.TRUST to "Trust",
    RuleAction.LABEL to "Label only", RuleAction.REVIEW to "Ask me", RuleAction.NO_ACTION to "No action",
)
private fun actionName(a: RuleAction) = ACTIONS.firstOrNull { it.first == a }?.second ?: a.name

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ListChips(cats: List<Category>, selected: String?, allowNone: Boolean = true, onPick: (String?) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (allowNone) FilterChip(selected == null, { onPick(null) }, { Text("None") })
        cats.forEach { c -> FilterChip(selected == c.id, { onPick(c.id) }, { Text(c.name) }) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActionChips(action: RuleAction, onPick: (RuleAction) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { ACTIONS.forEach { (a, n) -> FilterChip(action == a, { onPick(a) }, { Text(n) }) } }
}

private fun lines(s: String) = s.split('\n', ',', ';', '،').map { it.trim() }.filter { it.isNotEmpty() }

// ================================================================ number groups ==
@Composable
fun NumberGroupsPage(vm: MainViewModel) {
    val groups by vm.numberGroups.collectAsStateWithLifecycle()
    val counts by vm.groupCounts.collectAsStateWithLifecycle()
    val cats by vm.catMap.collectAsStateWithLifecycle()
    var open by rememberSaveable { mutableStateOf<Long?>(null) }
    var creating by remember { mutableStateOf(false) }
    val current = groups.firstOrNull { it.id == open }
    if (current != null) { GroupDetail(vm, current, counts[current.id] ?: 0) { open = null }; return }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Text("A group holds many numbers or sender names with one behaviour. Add them in bulk; no rule per number.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(groups, key = { it.id }) { g ->
                SectionCard {
                    Row(Modifier.clickable { open = g.id }, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(g.name)
                            Text("${counts[g.id] ?: 0} numbers · ${actionName(g.action)}" + (g.categoryId?.let { " → ${cats[it]?.name ?: "?"}" } ?: "") + " · p${g.priority}",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(g.enabled, { on -> vm.run { vm.rr.saveGroup(g.copy(enabled = on)); vm.applyRulesNow() } })
                    }
                }
            }
        }
        ExtendedFloatingActionButton(onClick = { creating = true }, icon = { Icon(Icons.Outlined.Add, null) }, text = { Text("New group") }, modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp))
    }
    if (creating) GroupEditor(vm, NumberGroup(name = "", action = RuleAction.MOVE_TO_CATEGORY), { creating = false }) { id -> open = id }
}

@Composable
private fun GroupEditor(vm: MainViewModel, initial: NumberGroup, onDismiss: () -> Unit, onSaved: (Long) -> Unit = {}) {
    val cats by vm.categories.collectAsStateWithLifecycle()
    var g by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(if (initial.id == 0L) "New group" else "Edit group") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(g.name, { g = g.copy(name = it) }, label = { Text("Name") }, singleLine = true)
                OutlinedTextField(g.description, { g = g.copy(description = it) }, label = { Text("Description (optional)") })
                Text("Behaviour", style = MaterialTheme.typography.labelLarge)
                ActionChips(g.action) { g = g.copy(action = it) }
                if (g.action == RuleAction.MOVE_TO_CATEGORY) { Text("List", style = MaterialTheme.typography.labelLarge); ListChips(cats, g.categoryId) { g = g.copy(categoryId = it) } }
                OutlinedTextField(g.priority.toString(), { g = g.copy(priority = it.filter(Char::isDigit).take(4).toIntOrNull() ?: 0) }, label = { Text("Priority (higher wins)") }, singleLine = true)
                ToggleRow("Never treat as junk", null, g.forceKeep) { g = g.copy(forceKeep = it) }
                ToggleRow("Allow sender", "Counts as approved in Strict Sender Control", g.allowSender) { g = g.copy(allowSender = it) }
            }
        },
        confirmButton = { TextButton(enabled = g.name.isNotBlank() && (g.action != RuleAction.MOVE_TO_CATEGORY || g.categoryId != null), onClick = {
            vm.run { val id = vm.rr.saveGroup(g); vm.applyRulesNow(); onSaved(id) }; onDismiss() }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GroupDetail(vm: MainViewModel, group: NumberGroup, count: Int, onBack: () -> Unit) {
    val groups by vm.numberGroups.collectAsStateWithLifecycle()
    val cats by vm.catMap.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    var bulk by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf<List<NumberEntry>>(emptyList()) }
    var limit by remember { mutableIntStateOf(100) }
    var selected by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var reload by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf(false) }
    var moveDialog by remember { mutableStateOf(false) }
    var mergeDialog by remember { mutableStateOf(false) }
    var deleteDialog by remember { mutableStateOf(false) }
    var sim by remember { mutableStateOf<SimResult?>(null) }
    LaunchedEffect(group.id, query, limit, reload, count) { entries = vm.rr.entriesPage(group.id, query, limit, 0) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            TextButton(onClick = onBack) { Icon(Icons.Outlined.ArrowBack, null); Spacer(Modifier.width(6.dp)); Text("Groups") }
            Text(group.name, style = MaterialTheme.typography.titleLarge)
            Text("$count numbers · ${actionName(group.action)}" + (group.categoryId?.let { " → ${cats[it]?.name ?: "?"}" } ?: ""), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row { TextButton(onClick = { editing = true }) { Text("Edit") }
                if (group.kind == GroupKind.CUSTOM) TextButton(onClick = { deleteDialog = true }) { Text("Delete group") }
                TextButton(onClick = { mergeDialog = true }) { Text("Merge into…") } }
        }
        item {
            OutlinedTextField(bulk, { bulk = it }, label = { Text("Add numbers (one per line)") }, minLines = 3, modifier = Modifier.fillMaxWidth(),
                supportingText = { Text("0912*  starts with · *0000*  contains · *99  ends with · /regex/ · or a plain number") })
            Row {
                Button(enabled = bulk.isNotBlank(), onClick = { vm.run {
                    val r = vm.rr.addNumbers(group.id, bulk)
                    message = "Added ${r.added}" + (if (r.duplicates > 0) ", ${r.duplicates} already there" else "") + (if (r.invalid > 0) ", ${r.invalid} not understood" else "") +
                        (if (r.conflicts.isNotEmpty()) ". ${r.conflicts.size} numbers are also in another group." else "")
                    bulk = ""; reload++; vm.applyRulesNow() } }) { Text("Add") }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(enabled = bulk.isNotBlank(), onClick = { vm.run { sim = vm.rr.simulateNumbers(bulk) } }) { Text("Test on my messages") }
            }
            message?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
            sim?.let { r -> Text("Would match ${r.matched} of your last ${r.total} messages." + (if (r.samples.isNotEmpty()) " For example: " + r.samples.joinToString(", ") { it.sender } else ""), style = MaterialTheme.typography.bodySmall) }
        }
        item { OutlinedTextField(query, { query = it; limit = 100 }, label = { Text("Search in this group") }, singleLine = true, leadingIcon = { Icon(Icons.Outlined.Search, null) }, modifier = Modifier.fillMaxWidth()) }
        if (selected.isNotEmpty()) item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${selected.size} selected", Modifier.weight(1f))
                TextButton(onClick = { moveDialog = true }) { Text("Move") }
                TextButton(onClick = { vm.run { vm.rr.removeEntries(selected.toList()); selected = emptySet(); reload++; vm.applyRulesNow() } }) { Text("Remove") }
            }
        }
        items(entries, key = { it.id }) { e ->
            Row(Modifier.fillMaxWidth().clickable { selected = if (e.id in selected) selected - e.id else selected + e.id }, verticalAlignment = Alignment.CenterVertically) {
                Checkbox(e.id in selected, { on -> selected = if (on) selected + e.id else selected - e.id })
                Column(Modifier.weight(1f)) { Text(NumberEntries.display(e)); if (e.note.isNotBlank()) Text(e.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
        }
        if (query.isBlank() && entries.size >= limit) item { TextButton(onClick = { limit += 200 }) { Text("Show more") } }
        if (entries.isEmpty()) item { Text("No numbers.", style = MaterialTheme.typography.bodySmall) }
    }
    if (editing) GroupEditor(vm, group, { editing = false })
    if (moveDialog) PickGroupDialog(groups.filter { it.id != group.id }, "Move to group", { moveDialog = false }) { to ->
        vm.run { vm.rr.moveEntries(selected.toList(), to); selected = emptySet(); reload++; vm.applyRulesNow() } }
    if (mergeDialog) PickGroupDialog(groups.filter { it.id != group.id }, "Merge into", { mergeDialog = false }) { to ->
        vm.run { vm.rr.mergeGroups(group.id, to); vm.applyRulesNow() }; onBack() }
    if (deleteDialog) AlertDialog(onDismissRequest = { deleteDialog = false }, title = { Text("Delete “${group.name}”?") },
        text = { Text("Its $count numbers are removed from the group. Messages stay where they are. A version is saved first.") },
        confirmButton = { TextButton(onClick = { deleteDialog = false; vm.run { vm.rr.deleteGroup(group.id); vm.applyRulesNow() }; onBack() }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { deleteDialog = false }) { Text("Cancel") } })
}

@Composable
fun PickGroupDialog(groups: List<NumberGroup>, title: String, onDismiss: () -> Unit, onPick: (Long) -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text(title) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { groups.forEach { g -> TextButton(onClick = { onPick(g.id); onDismiss() }) { Text(g.name) } } } },
        confirmButton = {}, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

// ================================================================== text rules ==
@Composable
fun ContentRulesPage(vm: MainViewModel) {
    val rules by vm.contentRules.collectAsStateWithLifecycle()
    val groups by vm.contentGroups.collectAsStateWithLifecycle()
    val cats by vm.catMap.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<ContentRule?>(null) }
    var newGroup by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Text("Text rules look at what a message says, for any sender, including unknown ones.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            item { OutlinedButton(onClick = { newGroup = true }) { Text("New text group") } }
            items(groups, key = { "g" + it.id }) { g ->
                SectionCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) { Text(g.name); Text("${rules.count { it.groupId == g.id }} rules", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        Switch(g.enabled, { on -> vm.run { vm.rr.saveContentGroup(g.copy(enabled = on)); vm.applyRulesNow() } })
                        IconButton(onClick = { vm.run { vm.rr.deleteContentGroup(g.id); vm.applyRulesNow() } }) { Icon(Icons.Outlined.Delete, "Delete group") }
                    }
                }
            }
            items(rules, key = { "r" + it.id }) { r ->
                SectionCard {
                    Row(Modifier.clickable { editing = r }, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(r.name + if (r.builtIn) " (built-in)" else "")
                            Text((r.keywords + r.phrases).take(5).joinToString(", ").ifEmpty { r.regex ?: "" } + " · " + actionName(r.action) +
                                (r.categoryId?.let { " → ${cats[it]?.name ?: "?"}" } ?: "") + (groups.firstOrNull { it.id == r.groupId }?.let { " · ${it.name}" } ?: ""),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(r.enabled, { on -> vm.run { vm.rr.saveContentRule(r.copy(enabled = on)); vm.applyRulesNow() } })
                        IconButton(onClick = { vm.run { vm.rr.deleteContentRule(r.id); vm.applyRulesNow() } }) { Icon(Icons.Outlined.Delete, "Delete rule") }
                    }
                }
            }
        }
        ExtendedFloatingActionButton(onClick = { editing = ContentRule(name = "", action = RuleAction.MOVE_TO_CATEGORY) }, icon = { Icon(Icons.Outlined.Add, null) },
            text = { Text("New text rule") }, modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp))
    }
    editing?.let { ContentRuleEditor(vm, it, groups) { editing = null } }
    if (newGroup) {
        var name by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { newGroup = false }, title = { Text("New text group") },
            text = { OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true) },
            confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { vm.run { vm.rr.saveContentGroup(ContentGroup(name = name.trim())) }; newGroup = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { newGroup = false }) { Text("Cancel") } })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ContentRuleEditor(vm: MainViewModel, initial: ContentRule, groups: List<ContentGroup>, onDismiss: () -> Unit) {
    val cats by vm.categories.collectAsStateWithLifecycle()
    var r by remember { mutableStateOf(initial) }
    var kw by remember { mutableStateOf(initial.keywords.joinToString("\n")) }
    var ph by remember { mutableStateOf(initial.phrases.joinToString("\n")) }
    var ex by remember { mutableStateOf(initial.excluded.joinToString("\n")) }
    var rx by remember { mutableStateOf(initial.regex ?: "") }
    var sample by remember { mutableStateOf("") }
    var sim by remember { mutableStateOf<SimResult?>(null) }
    fun built() = r.copy(keywords = lines(kw), phrases = lines(ph), excluded = lines(ex), regex = rx.trim().ifEmpty { null })
    val rxError = if (rx.isNotBlank()) RuleEngine.validateRegex(rx) else null
    val b = built()
    val canSave = r.name.isNotBlank() && b.hasTerms && rxError == null && (r.action != RuleAction.MOVE_TO_CATEGORY || r.categoryId != null)
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(if (initial.id == 0L) "New text rule" else "Edit text rule") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(r.name, { r = r.copy(name = it) }, label = { Text("Name") }, singleLine = true)
                OutlinedTextField(kw, { kw = it }, label = { Text("Words (one per line)") }, minLines = 2)
                OutlinedTextField(ph, { ph = it }, label = { Text("Phrases (optional)") }, minLines = 1)
                OutlinedTextField(ex, { ex = it }, label = { Text("Not when it contains (optional)") }, minLines = 1)
                OutlinedTextField(rx, { rx = it }, label = { Text("Regex (optional)") }, singleLine = true, isError = rxError != null, supportingText = { rxError?.let { Text(it) } })
                ToggleRow("All words must be present", "Off: any one word is enough", r.matchAll) { r = r.copy(matchAll = it) }
                ToggleRow("Whole words only", null, r.wholeWord) { r = r.copy(wholeWord = it) }
                ToggleRow("Match capital letters exactly", null, r.caseSensitive) { r = r.copy(caseSensitive = it) }
                Text("Behaviour", style = MaterialTheme.typography.labelLarge)
                ActionChips(r.action) { r = r.copy(action = it) }
                if (r.action == RuleAction.MOVE_TO_CATEGORY) { Text("List", style = MaterialTheme.typography.labelLarge); ListChips(cats, r.categoryId) { r = r.copy(categoryId = it) } }
                if (groups.isNotEmpty()) {
                    Text("Text group", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(r.groupId == null, { r = r.copy(groupId = null) }, { Text("None") })
                        groups.forEach { g -> FilterChip(r.groupId == g.id, { r = r.copy(groupId = g.id) }, { Text(g.name) }) }
                    }
                }
                OutlinedTextField(r.priority.toString(), { r = r.copy(priority = it.filter(Char::isDigit).take(4).toIntOrNull() ?: 0) }, label = { Text("Priority (higher wins)") }, singleLine = true)
                OutlinedTextField(sample, { sample = it }, label = { Text("Test text (optional)") }, singleLine = true,
                    supportingText = { if (sample.isNotEmpty() && b.hasTerms) Text(if (RuleSet.contentMatches(b, sample)) "Matches" else "Doesn't match") })
                OutlinedButton(enabled = b.hasTerms && rxError == null, onClick = { vm.run { sim = vm.rr.simulateContent(b) } }) { Text("Test on my messages") }
                sim?.let { s -> Text("Would match ${s.matched} of your last ${s.total} messages.", style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = { TextButton(enabled = canSave, onClick = { vm.run { vm.rr.saveContentRule(b); vm.applyRulesNow() }; onDismiss() }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// ============================================================== combined rules ==
@Composable
fun CombinedRulesPage(vm: MainViewModel) {
    val rules by vm.combinedRules.collectAsStateWithLifecycle()
    val cats by vm.catMap.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<CombinedRule?>(null) }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 96.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Text("Combine number groups with text groups: for example, a bank's OTP texts go to OTPs while its other texts go to Finance.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            items(rules, key = { it.id }) { r ->
                SectionCard {
                    Row(Modifier.clickable { editing = r }, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(r.name)
                            Text("${r.op.name.lowercase().replace('_', ' ')} · ${actionName(r.action)}" + (r.categoryId?.let { " → ${cats[it]?.name ?: "?"}" } ?: "") + " · p${r.priority}",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(r.enabled, { on -> vm.run { vm.rr.saveCombined(r.copy(enabled = on)); vm.applyRulesNow() } })
                        IconButton(onClick = { vm.run { vm.rr.deleteCombined(r.id); vm.applyRulesNow() } }) { Icon(Icons.Outlined.Delete, "Delete rule") }
                    }
                }
            }
        }
        ExtendedFloatingActionButton(onClick = { editing = CombinedRule(name = "") }, icon = { Icon(Icons.Outlined.Add, null) }, text = { Text("New combined rule") }, modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp))
    }
    editing?.let { CombinedEditor(vm, it) { editing = null } }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CombinedEditor(vm: MainViewModel, initial: CombinedRule, onDismiss: () -> Unit) {
    val cats by vm.categories.collectAsStateWithLifecycle()
    val groups by vm.numberGroups.collectAsStateWithLifecycle()
    val cgroups by vm.contentGroups.collectAsStateWithLifecycle()
    var r by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(if (initial.id == 0L) "New combined rule" else "Edit combined rule") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(r.name, { r = r.copy(name = it) }, label = { Text("Name") }, singleLine = true)
                Text("Sender is in", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    groups.forEach { g -> FilterChip(g.id in r.senderGroupIds, { r = r.copy(senderGroupIds = if (g.id in r.senderGroupIds) r.senderGroupIds - g.id else r.senderGroupIds + g.id) }, { Text(g.name) }) }
                }
                ToggleRow("Also unknown senders", "Senders in no group", r.includeUnknownSenders) { r = r.copy(includeUnknownSenders = it) }
                Text("Text is in", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    cgroups.forEach { g -> FilterChip(g.id in r.contentGroupIds, { r = r.copy(contentGroupIds = if (g.id in r.contentGroupIds) r.contentGroupIds - g.id else r.contentGroupIds + g.id) }, { Text(g.name) }) }
                }
                if (cgroups.isEmpty()) Text("Make a text group first (Text rules).", style = MaterialTheme.typography.bodySmall)
                Text("Combine", style = MaterialTheme.typography.labelLarge)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(r.op == CombineOp.AND, { r = r.copy(op = CombineOp.AND) }, { Text("Sender AND text") })
                    FilterChip(r.op == CombineOp.OR, { r = r.copy(op = CombineOp.OR) }, { Text("Sender OR text") })
                    FilterChip(r.op == CombineOp.AND_NOT, { r = r.copy(op = CombineOp.AND_NOT) }, { Text("Sender but NOT text") })
                }
                Text("Behaviour", style = MaterialTheme.typography.labelLarge)
                ActionChips(r.action) { r = r.copy(action = it) }
                if (r.action == RuleAction.MOVE_TO_CATEGORY) { Text("List", style = MaterialTheme.typography.labelLarge); ListChips(cats, r.categoryId) { r = r.copy(categoryId = it) } }
                OutlinedTextField(r.priority.toString(), { r = r.copy(priority = it.filter(Char::isDigit).take(4).toIntOrNull() ?: 0) }, label = { Text("Priority (higher wins)") }, singleLine = true)
            }
        },
        confirmButton = { TextButton(enabled = r.name.isNotBlank() && (r.hasSenderSide || r.hasContentSide) && (r.action != RuleAction.MOVE_TO_CATEGORY || r.categoryId != null),
            onClick = { vm.run { vm.rr.saveCombined(r); vm.applyRulesNow() }; onDismiss() }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// ============================================================ New & Unrecognized ==
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DiscoveryPage(vm: MainViewModel) {
    val pending by vm.pendingObservations.collectAsStateWithLifecycle()
    val resolved by vm.resolvedObservations.collectAsStateWithLifecycle()
    val cats by vm.categories.collectAsStateWithLifecycle()
    val groups by vm.numberGroups.collectAsStateWithLifecycle()
    var showResolved by remember { mutableStateOf(false) }
    var pickList by remember { mutableStateOf<Pair<Observation, ReviewDecision>?>(null) }
    var pickGroup by remember { mutableStateOf<Observation?>(null) }
    val df = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Text("Senders and kinds of text you have no rule for. Each appears once, however many messages it sends.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (pending.isEmpty()) item { Text("Nothing is waiting.", style = MaterialTheme.typography.bodyMedium) }
        items(pending, key = { it.id }) { o ->
            SectionCard {
                val isContent = o.kind == ObservationKind.NEW_CONTENT
                Text(if (isContent) "New kind of text: ${o.patternKey.replace('+', ' ')}" else o.sender, style = MaterialTheme.typography.titleSmall)
                Text(when (o.kind) {
                    ObservationKind.NEW_SENDER -> "New sender"
                    ObservationKind.NEW_CONTENT -> "Known sender, new text" + if (o.senders.size > 1) " · ${o.senders.size} senders" else ""
                    ObservationKind.NEW_SENDER_AND_CONTENT -> "New sender and new text"
                } + " · ${o.count} messages · last ${df.format(Date(o.lastSeen))}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                o.examples.forEach { Text("“$it”", style = MaterialTheme.typography.bodySmall, maxLines = 2) }
                o.aiCategoryId?.let { id -> if (o.aiConfidence > 0f) Text("Suggested: ${cats.firstOrNull { it.id == id }?.name ?: id} (${(o.aiConfidence * 100).toInt()}%)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (!isContent) {
                        AssistChip(onClick = { pickList = o to ReviewDecision.ASSIGN_CATEGORY }, label = { Text("Move to list") })
                        AssistChip(onClick = { pickGroup = o }, label = { Text("Add to group") })
                        AssistChip(onClick = { vm.resolveObservation(o, ReviewDecision.JUNK) }, label = { Text("Junk") })
                        AssistChip(onClick = { vm.resolveObservation(o, ReviewDecision.BLOCK) }, label = { Text("Block") })
                        AssistChip(onClick = { vm.resolveObservation(o, ReviewDecision.TRUST) }, label = { Text("Trust") })
                    }
                    if (o.patternKey.isNotEmpty()) AssistChip(onClick = { pickList = o to ReviewDecision.CONTENT_RULE }, label = { Text("Make text rule") })
                    AssistChip(onClick = { vm.resolveObservation(o, ReviewDecision.DISMISS) }, label = { Text("Dismiss") })
                }
            }
        }
        item { TextButton(onClick = { showResolved = !showResolved }) { Text(if (showResolved) "Hide handled" else "Show handled (${resolved.size})") } }
        if (showResolved) items(resolved, key = { "r" + it.id }) { o ->
            Text("${if (o.kind == ObservationKind.NEW_CONTENT) o.patternKey.replace('+', ' ') else o.sender} · ${o.decision?.name?.lowercase()?.replace('_', ' ') ?: "handled"}", style = MaterialTheme.typography.bodySmall)
        }
    }
    pickList?.let { (o, d) ->
        AlertDialog(onDismissRequest = { pickList = null }, title = { Text("Which list?") },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) { cats.forEach { c -> TextButton(onClick = { vm.resolveObservation(o, d, listId = c.id); pickList = null }) { Text(c.name) } } } },
            confirmButton = {}, dismissButton = { TextButton(onClick = { pickList = null }) { Text("Cancel") } })
    }
    pickGroup?.let { o ->
        var name by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { pickGroup = null }, title = { Text("Add to group") },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                groups.forEach { g -> TextButton(onClick = { vm.resolveObservation(o, ReviewDecision.ADD_TO_GROUP, groupId = g.id); pickGroup = null }) { Text(g.name) } }
                OutlinedTextField(name, { name = it }, label = { Text("Or a new group") }, singleLine = true)
                TextButton(enabled = name.isNotBlank(), onClick = { vm.resolveObservation(o, ReviewDecision.NEW_GROUP, newGroupName = name.trim()); pickGroup = null }) { Text("Create group") }
            } },
            confirmButton = {}, dismissButton = { TextButton(onClick = { pickGroup = null }) { Text("Cancel") } })
    }
}
