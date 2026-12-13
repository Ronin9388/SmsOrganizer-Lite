package app.smsorganizer.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.smsorganizer.data.Look
import app.smsorganizer.domain.Section
import app.smsorganizer.domain.Senders

internal enum class Dest(val label: String, val icon: ImageVector, val section: Section?) {
    Inbox("Inbox", Icons.Outlined.Inbox, null),
    People("People", Icons.Outlined.People, Section.PEOPLE),
    Sorting("Sorting", Icons.Outlined.Tune, Section.SORTING),
    Ai("AI", Icons.Outlined.AutoAwesome, Section.AI),
    Settings("Settings", Icons.Outlined.Settings, Section.SETTINGS),
}

@Composable
fun AppRoot(vm: MainViewModel, actions: Actions) {
    val s by vm.settings.collectAsStateWithLifecycle()
    val loaded by vm.settingsLoaded.collectAsStateWithLifecycle()
    val thread by vm.thread.collectAsStateWithLifecycle()
    val compose by vm.composeOpen.collectAsStateWithLifecycle()
    val otp by vm.otpCurrent.collectAsStateWithLifecycle()
    val otpList by vm.otpList.collectAsStateWithLifecycle()
    var dest by vm.destState

    Surface(color = MaterialTheme.colorScheme.background) {
        // Until the saved settings are read, show nothing. Showing the first-steps page here was the "it goes back to first steps" bug.
        if (!loaded) { Box(Modifier.fillMaxSize()); return@Surface }
        // First steps only on the very first run. Losing SMS access later shows a banner in the Inbox instead of throwing you out.
        // Once the app really is the default SMS app, the first-steps page has done its job: move on by itself, no Continue tap needed.
        val acc by vm.access.collectAsStateWithLifecycle()
        LaunchedEffect(acc.hasSmsAccess, s.onboarded) { if (acc.hasSmsAccess && !s.onboarded) vm.update { copy(onboarded = true) } }
        if (!s.onboarded) { Onboarding(vm, actions); return@Surface }
        PinGate(vm, Section.APP) {
            val t = thread
            if (t != null) ThreadScreen(vm, t, actions) else Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                bottomBar = {
                    NavigationBar(containerColor = if (s.look == Look.IOS) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.primaryContainer) {
                        Dest.entries.forEach { d ->
                            val sel = dest == d
                            NavigationBarItem(selected = sel, onClick = { dest = d }, icon = { Icon(d.icon, d.label) },
                                label = { Text(d.label, maxLines = 1, softWrap = false, fontSize = 11.sp, fontWeight = if (sel) androidx.compose.ui.text.font.FontWeight.Bold else androidx.compose.ui.text.font.FontWeight.Normal) },
                                alwaysShowLabel = true,
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.onPrimary, indicatorColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant, unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant))
                        }
                    }
                },
            ) { pad ->
                Box(Modifier.padding(pad)) {
                    val screen: @Composable () -> Unit = {
                        when (dest) {
                            Dest.Inbox -> InboxScreen(vm, actions)
                            Dest.People -> PeopleScreen(vm, actions)
                            Dest.Sorting -> SortingScreen(vm)
                            Dest.Ai -> AiScreen(vm, actions)
                            Dest.Settings -> SettingsScreen(vm, actions)
                        }
                    }
                    dest.section?.let { PinGate(vm, it, screen) } ?: screen()
                }
            }
            DeleteConfirm(vm)
            if (compose) ComposeDialog(vm, actions) { vm.composeOpen.value = false }
            otp?.let { OtpPopup(vm, it) { vm.otpCurrent.value = null } }
            otpList?.let { OtpListDialog(vm, it) { vm.otpList.value = null } }
        }
    }
}

private data class Recipient(val name: String?, val number: String)

/**
 * New message, the way most messaging apps do it: a "To" line where every person you add becomes a chip (type a name or number, or
 * pick from your contacts), the contact list underneath, and the message box with a send button at the bottom.
 * Several people each get their own text; it is not a group chat.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ComposeDialog(vm: MainViewModel, actions: Actions, onDismiss: () -> Unit) {
    val access by vm.access.collectAsStateWithLifecycle()
    val contacts by vm.deviceContacts.collectAsStateWithLifecycle()
    var to by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    val chosen = remember { mutableStateListOf<Recipient>().also { l -> vm.composePrefill.value.forEach { l += Recipient(it.first, it.second) }; vm.composePrefill.value = emptyList() } }
    var keypad by remember { mutableStateOf(false) }
    var simChoice by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(access.contacts) { if (access.contacts && contacts.isEmpty()) vm.reloadContacts() }
    androidx.activity.compose.BackHandler { onDismiss() }
    val typed = Senders.dialable(to)
    val have = chosen.map { Senders.core(it.number) }.toSet()
    val list = remember(to, contacts, chosen.size) {
        (if (to.isBlank()) contacts.sortedBy { it.name.lowercase() } else vm.searchContacts(to, 40)).filter { Senders.core(it.number) !in have }
    }
    val toFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { runCatching { toFocus.requestFocus() } }
    fun add(r: Recipient) {
        if (chosen.size >= 50) { vm.note.value = "Up to 50 people at a time."; return }
        if (Senders.core(r.number) !in have) chosen += r
        to = ""
    }
    // Everyone who will get the text, including a number typed but not yet turned into a chip.
    val recipients = chosen.map { it.number } + listOfNotNull(typed?.takeIf { Senders.core(it) !in have })
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                IconButton(onClick = onDismiss) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") }
                Text("New message", style = MaterialTheme.typography.titleLarge)
            }
            // ---- To line: chips + the field ----
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text("To", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(12.dp))
                FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.Center) {
                    chosen.forEach { c ->
                        InputChip(selected = false, onClick = { chosen.remove(c) }, label = { Text(c.name?.takeIf { it.isNotBlank() } ?: c.number, maxLines = 1) },
                            trailingIcon = { Icon(Icons.Outlined.Close, "Remove", Modifier.size(16.dp)) })
                    }
                    TextField(to, { v ->
                        // A comma, semicolon or new line finishes a recipient.
                        if (v.endsWith(",") || v.endsWith(";") || v.endsWith("\n") || v.endsWith("\u060C")) { Senders.dialable(v.dropLast(1))?.let { add(Recipient(null, it)) } ?: run { to = v.dropLast(1) } } else to = v
                    }, singleLine = true, modifier = Modifier.widthIn(min = 150.dp).focusRequester(toFocus),
                        placeholder = { Text(if (chosen.isEmpty()) "Type a name or number" else "Add another") },
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = if (keypad) androidx.compose.ui.text.input.KeyboardType.Phone else androidx.compose.ui.text.input.KeyboardType.Text,
                            imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { typed?.let { add(Recipient(null, it)) } }),
                        colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent, focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent))
                }
                IconButton(onClick = { keypad = !keypad }) { Icon(if (keypad) Icons.Outlined.Keyboard else Icons.Outlined.Dialpad, if (keypad) "Keyboard" else "Keypad") }
            }
            HorizontalDivider()
            if (recipients.size > 1) Text("Each person gets their own text. Replies come back to you one by one; it isn't a group chat.", style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp, 6.dp))
            // ---- who: typed number, then contacts ----
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                if (typed != null && Senders.core(typed) !in have) item(key = "typed") {
                    Row(Modifier.fillMaxWidth().clickable { add(Recipient(null, typed)) }.padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Icon(Icons.Outlined.Person, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(16.dp))
                        Column { Text("Send to $typed"); Text("Phone number", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
                if (!access.contacts) item(key = "perm") {
                    TextButton(onClick = { actions.requestPermissions(arrayOf(android.Manifest.permission.READ_CONTACTS)) }, modifier = Modifier.padding(horizontal = 8.dp)) { Text("Allow contacts to search by name") }
                }
                if (access.contacts && list.isEmpty() && to.isNotBlank() && typed == null) item(key = "none") {
                    Text("No contacts match.", Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (list.isNotEmpty()) item(key = "hdr") { Text("Contacts", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp, 12.dp, 16.dp, 4.dp)) }
                items(list, key = { it.name + "|" + it.number }) { c ->
                    Row(Modifier.fillMaxWidth().clickable { add(Recipient(c.name, c.number)) }.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Avatar(c.name.ifBlank { c.number }, c.photo, 40.dp)
                        Spacer(Modifier.width(16.dp))
                        Column {
                            Text(c.name.ifBlank { c.number }, maxLines = 1)
                            Text(c.number, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                        }
                    }
                }
            }
            // ---- message bar ----
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = androidx.compose.ui.Alignment.Bottom) {
                OutlinedTextField(body, { body = it }, placeholder = { Text("Text message") }, maxLines = 5, modifier = Modifier.weight(1f),
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp))
                Spacer(Modifier.width(8.dp))
                SimPicker(vm, actions, simChoice, -1) { simChoice = it }
                FilledIconButton(enabled = recipients.isNotEmpty() && body.isNotBlank(), onClick = {
                    if (recipients.size == 1) {
                        val d = recipients[0]
                        if (vm.send(d, body, simChoice ?: -1)) { vm.openThread(Senders.core(d), d); onDismiss() }
                    } else if (vm.sendMany(recipients, body, simChoice ?: -1)) onDismiss()
                }, modifier = Modifier.size(52.dp)) { Icon(Icons.AutoMirrored.Outlined.Send, "Send") }
            }
        }
    }
}
