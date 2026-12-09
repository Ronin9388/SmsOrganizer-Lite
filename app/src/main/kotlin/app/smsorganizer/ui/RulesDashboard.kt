package app.smsorganizer.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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

/** The Rules page: a dashboard of cards, each opening one area (groups, text rules, discovery, learning...). */
@Composable
fun RulesDashboard(vm: MainViewModel, legacyPage: @Composable () -> Unit) {
    var sub by rememberSaveable { mutableStateOf("home") }
    BackHandler(sub != "home") { sub = "home" }
    Column(Modifier.fillMaxSize()) {
        if (sub != "home") {
            TextButton(onClick = { sub = "home" }, modifier = Modifier.padding(horizontal = 8.dp)) {
                Icon(Icons.Outlined.ArrowBack, null); Spacer(Modifier.width(6.dp)); Text("Rules")
            }
        }
        when (sub) {
            "home" -> RulesHome(vm) { sub = it }
            "mode" -> ModePage(vm)
            "new" -> DiscoveryPage(vm)
            "groups" -> NumberGroupsPage(vm)
            "content" -> ContentRulesPage(vm)
            "combined" -> CombinedRulesPage(vm)
            "learning" -> LearningPage(vm)
            "versions" -> VersionsPage(vm)
            "test" -> TestPage(vm)
            "legacy" -> legacyPage()
        }
    }
}

@Composable
private fun RulesHome(vm: MainViewModel, open: (String) -> Unit) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val groups by vm.numberGroups.collectAsStateWithLifecycle()
    val counts by vm.groupCounts.collectAsStateWithLifecycle()
    val content by vm.contentRules.collectAsStateWithLifecycle()
    val combined by vm.combinedRules.collectAsStateWithLifecycle()
    val pending by vm.unrecognizedCount.collectAsStateWithLifecycle()
    val legacy by vm.rules.collectAsStateWithLifecycle()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text("Group numbers and texts once, then reuse them in any rule.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        item { DashCard("Classification control", modeName(s.classificationMode), Icons.Outlined.Tune, null) { open("mode") } }
        item { DashCard("New & Unrecognized", if (pending == 0) "Nothing waiting" else "$pending waiting for you", Icons.Outlined.NewReleases, pending.takeIf { it > 0 }) { open("new") } }
        item { DashCard("Number groups", "${groups.size} groups · ${counts.values.sum()} numbers", Icons.Outlined.Groups, null) { open("groups") } }
        item { DashCard("Text rules", "${content.size} rules", Icons.Outlined.TextFields, null) { open("content") } }
        item { DashCard("Combined rules", "${combined.size} rules · sender group + text", Icons.Outlined.CallMerge, null) { open("combined") } }
        item { DashCard("Learning", "Suggestions, history, confidence", Icons.Outlined.School, null) { open("learning") } }
        item { DashCard("Test a message", "See which rule would decide and why", Icons.Outlined.FactCheck, null) { open("test") } }
        item { DashCard("Versions", "Go back to an earlier set of rules", Icons.Outlined.History, null) { open("versions") } }
        item { DashCard("Other rules", "${legacy.size} built-in and classic rules", Icons.Outlined.Rule, null) { open("legacy") } }
    }
}

@Composable
private fun DashCard(title: String, subtitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector, badge: Int?, onClick: () -> Unit) {
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (badge != null) Badge { Text(badge.toString()) }
            Icon(Icons.Outlined.ChevronRight, null)
        }
    }
}

fun modeName(m: ClassificationMode) = when (m) {
    ClassificationMode.AI -> "AI mode"; ClassificationMode.BALANCED -> "Balanced mode"; ClassificationMode.MANUAL -> "Manual mode"
}

// ===================================================== classification control ==
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModePage(vm: MainViewModel) {
    val s by vm.settings.collectAsStateWithLifecycle()
    var report by remember { mutableStateOf<CalibrationReport?>(null) }
    LaunchedEffect(Unit) { report = vm.rr.calibration() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text("Who sorts messages that none of your rules decide?", style = MaterialTheme.typography.titleMedium) }
        item {
            Seg(listOf(ClassificationMode.MANUAL to "Manual", ClassificationMode.BALANCED to "Balanced", ClassificationMode.AI to "AI"), s.classificationMode) { m -> vm.update(reclassify = false) { copy(classificationMode = m) } }
        }
        item {
            Text(
                when (s.classificationMode) {
                    ClassificationMode.MANUAL -> "Only your rules and earlier choices sort messages. Everything else waits in New & Unrecognized. AI may suggest, never decide."
                    ClassificationMode.BALANCED -> "Rules first. Learning and AI sort a message only when they are very sure; anything unsure waits for you."
                    ClassificationMode.AI -> "Rules first, then learning and AI sort most new messages by themselves. Unsure ones still wait for you."
                }, style = MaterialTheme.typography.bodyMedium,
            )
        }
        item { Text("AI and learning can never block a sender or create a rule by themselves. Anything sent to Junk can be moved back.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        item {
            SectionCard("Confidence") {
                Text("Sort by itself at ${(s.confAutoAt * 100).toInt()}% or more")
                Slider(s.confAutoAt, { v -> vm.update { copy(confAutoAt = v.coerceAtLeast(confReviewAt + 0.05f)) } }, valueRange = 0.6f..1f)
                Text("Ask me from ${(s.confReviewAt * 100).toInt()}% up to that")
                Slider(s.confReviewAt, { v -> vm.update { copy(confReviewAt = v.coerceAtMost(confAutoAt - 0.05f)) } }, valueRange = 0.4f..0.95f)
                ToggleRow("Also sort in between", "Apply suggestions between the two levels without asking", s.confMidAuto) { v -> vm.update { copy(confMidAuto = v) } }
            }
        }
        item {
            SectionCard("New & Unrecognized") {
                ToggleRow("Watch known senders too", "Also list unfamiliar kinds of text from senders you already know", s.watchKnownSenders) { v -> vm.update { copy(watchKnownSenders = v) } }
                ToggleRow("Keep example texts", "Off: only counts and times are stored", s.keepExamples) { v -> vm.update { copy(keepExamples = v) } }
                OutlinedButton(onClick = { vm.run { vm.rr.clearExamples() }; vm.say("Examples cleared.") }) { Text("Delete saved examples") }
            }
        }
        item {
            val r = report
            SectionCard("How accurate was automatic sorting?") {
                if (r == null || r.samples == 0) Text("Not enough history yet.", style = MaterialTheme.typography.bodySmall)
                else {
                    r.buckets.forEach { b -> if (b.decisions > 0) Text("${(b.from * 100).toInt()}–${(b.to * 100).toInt()}%: ${(b.accuracy * 100).toInt()}% kept (${b.decisions})", style = MaterialTheme.typography.bodySmall) }
                    r.suggestedAutoAt?.let { v ->
                        Text("Based on ${r.samples} decisions, automatic sorting from ${(v * 100).toInt()}% was kept almost always.", style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { vm.update { copy(confAutoAt = v.coerceAtLeast(confReviewAt + 0.05f)) } }) { Text("Use ${(v * 100).toInt()}%") }
                    }
                }
            }
        }
    }
}

// ========================================================= test a message ==
@Composable
private fun TestPage(vm: MainViewModel) {
    val cats by vm.catMap.collectAsStateWithLifecycle()
    var sender by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<Decision?>(null) }
    Column(Modifier.padding(16.dp, 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(sender, { sender = it }, label = { Text("Sender") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(body, { body = it }, label = { Text("Message text") }, modifier = Modifier.fillMaxWidth(), minLines = 3)
        Button(enabled = sender.isNotBlank() && body.isNotBlank(), onClick = { vm.run { result = vm.explain(sender, body) } }) { Text("Test") }
        result?.let { d ->
            SectionCard("Result") {
                Text("List: ${cats[d.categoryId]?.name ?: d.categoryId}")
                Text(if (d.requiresReview) "Waits for your decision" else if (d.blocked) "Blocked (kept in Junk)" else "Sorted automatically")
                if (d.explanation.isNotBlank()) Text(d.explanation, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                d.suggestion?.let { Text("Suggestion: ${cats[it.categoryId]?.name ?: it.categoryId} (${(it.confidence * 100).toInt()}%)", style = MaterialTheme.typography.bodySmall) }
            }
        }
        Text("Nothing is saved by this test.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ================================================================= versions ==
@Composable
private fun VersionsPage(vm: MainViewModel) {
    val versions by vm.ruleVersions.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf<Long?>(null) }
    val df = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Button(onClick = { vm.run { vm.rr.snapshot("Saved by you"); vm.say("Version saved.") } }) { Text("Save a version now") } }
        item { Text("A version is saved automatically before big changes. Returning to one also saves the current state first.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(versions, key = { it.id }) { v ->
            SectionCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { Text(v.label); Text(df.format(Date(v.ts)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    TextButton(onClick = { confirm = v.id }) { Text("Return") }
                }
            }
        }
    }
    confirm?.let { id ->
        AlertDialog(onDismissRequest = { confirm = null }, title = { Text("Return to this version?") },
            text = { Text("Your current rules are saved first, so you can come back.") },
            confirmButton = { TextButton(onClick = { confirm = null; vm.run { if (vm.rr.restore(id)) { vm.applyRulesNow() } } }) { Text("Return") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } })
    }
}

// ================================================================== learning ==
@Composable
private fun LearningPage(vm: MainViewModel) {
    val cats by vm.catMap.collectAsStateWithLifecycle()
    val history by vm.classificationHistory.collectAsStateWithLifecycle()
    var suggestions by remember { mutableStateOf<List<RuleSuggestion>>(emptyList()) }
    var reload by remember { mutableIntStateOf(0) }
    var confirmClear by remember { mutableStateOf(false) }
    LaunchedEffect(reload) { suggestions = vm.rr.suggestions() }
    val df = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 4.dp, 16.dp, 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Text("Suggested rules", style = MaterialTheme.typography.titleMedium) }
        item { Text("Made from what you did again and again. Nothing is created until you approve it.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        if (suggestions.isEmpty()) item { Text("No suggestions yet.", style = MaterialTheme.typography.bodySmall) }
        items(suggestions, key = { it.ref }) { sg ->
            SectionCard {
                Text(when (sg.kind) {
                    SuggestionKind.SENDER_TO_CATEGORY -> "Always put ${sg.senderCore} in ${cats[sg.categoryId]?.name ?: sg.categoryId}"
                    SuggestionKind.CONTENT_RULE -> "Texts about “${sg.keywords.joinToString(" ")}” go to ${cats[sg.categoryId]?.name ?: sg.categoryId}"
                    SuggestionKind.BLOCK_SENDER -> "Block ${sg.senderCore}"
                })
                Text(sg.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row {
                    TextButton(onClick = { vm.run { vm.rr.approve(sg); vm.applyRulesNow(); reload++ } }) { Text("Approve") }
                    TextButton(onClick = { vm.run { vm.rr.rejectSuggestion(sg.ref); reload++ } }) { Text("Not now") }
                }
            }
        }
        item { Spacer(Modifier.height(4.dp)); Text("Recent decisions", style = MaterialTheme.typography.titleMedium) }
        items(history, key = { it.id }) { h ->
            SectionCard {
                Text("${h.senderCore} → ${cats[h.categoryId]?.name ?: h.categoryId ?: "-"}")
                Text(h.explanation.ifBlank { h.source.name.lowercase().replace('_', ' ') }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(df.format(Date(h.ts)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item { OutlinedButton(onClick = { confirmClear = true }) { Text("Delete learning data") } }
    }
    if (confirmClear) AlertDialog(onDismissRequest = { confirmClear = false }, title = { Text("Delete learning data?") },
        text = { Text("History, feedback and learned patterns are erased. Your rules and groups stay.") },
        confirmButton = { TextButton(onClick = { confirmClear = false; vm.run { vm.repoClearLearning(); reload++ } }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } })
}
