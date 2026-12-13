package app.smsorganizer.ui

import android.content.Intent
import android.provider.ContactsContract
import androidx.activity.compose.BackHandler
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.smsorganizer.data.MessageEntity
import app.smsorganizer.domain.SenderKind
import app.smsorganizer.domain.Senders

/** One conversation: everything this sender sent you and everything you sent them, with a reply box. */
@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ThreadScreen(vm: MainViewModel, ref: ThreadRef, actions: Actions) {
    // Coming back from the contacts app: pick up the new contact so its name shows and it counts as approved.
    val lifecycle = androidx.compose.ui.platform.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME && vm.access.value.contacts) vm.reloadContacts() }
        lifecycle.addObserver(obs)
        onDispose { lifecycle.removeObserver(obs) }
    }
    val ctx = LocalContext.current
    // On a dual-SIM phone each message shows which SIM it came in on or went out from.
    val simsNow by vm.sims.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.refreshSims() }
    val s by vm.settings.collectAsStateWithLifecycle()
    val names by vm.contactNames.collectAsStateWithLifecycle()
    val photos by vm.contactPhotos.collectAsStateWithLifecycle()
    val cats by vm.categories.collectAsStateWithLifecycle()
    val messages by remember(ref.core) { vm.observeThread(ref.core) }.collectAsStateWithLifecycle(emptyList())
    val unlocked by vm.unlocked.collectAsStateWithLifecycle()
    val listState = rememberLazyListState()
    var draft by remember { mutableStateOf("") }
    var menu by remember { mutableStateOf(false) }
    var moveAll by remember { mutableStateOf(false) }
    var rowMenu by remember { mutableStateOf<MessageEntity?>(null) }
    BackHandler { vm.closeThread() }

    val address = messages.firstOrNull()?.sender ?: ref.address
    val title = names[ref.core] ?: address
    val canReply = Senders.kind(address) != SenderKind.ALPHANUMERIC

    // Opening the conversation reads it; new messages that arrive while it is open are read too.
    LaunchedEffect(ref.core, messages.size) {
        if (s.markReadOnOpen && messages.any { !it.outgoing && !it.seen }) vm.markThreadSeen(ref.core)
        if (messages.isNotEmpty()) listState.scrollToItem(messages.lastIndex)
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Row(verticalAlignment = Alignment.CenterVertically) { Avatar(title, if (s.showPhotos) photos[ref.core] else null, 36.dp); Spacer(Modifier.width(10.dp)); Column { Text(title, maxLines = 1); if (title != address) Text(address, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) } } },
                navigationIcon = { IconButton(onClick = { vm.closeThread() }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") } },
                actions = {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "More") }
                    DropdownMenu(menu, { menu = false }, modifier = Modifier.widthIn(min = 200.dp, max = 320.dp)) {
                        // A real phone number: add it to the phone's contacts (opens the system "add contact" screen). Named senders (banks, shops) can only be approved.
                        val dial = Senders.dialable(address)
                        if (dial != null) DropdownMenuItem(text = { Text("Add to contact list") }, onClick = {
                            menu = false
                            val i = Intent(Intent.ACTION_INSERT_OR_EDIT).apply {
                                type = ContactsContract.Contacts.CONTENT_ITEM_TYPE
                                putExtra(ContactsContract.Intents.Insert.PHONE, dial)
                                putExtra(ContactsContract.Intents.Insert.PHONE_TYPE, ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE)
                            }
                            runCatching { ctx.startActivity(i) }.onFailure { vm.note.value = "No contacts app found." }
                        })
                        else DropdownMenuItem(text = { Text("Approve sender") }, onClick = { menu = false; messages.firstOrNull { !it.outgoing }?.let { vm.approve(it) } })
                        DropdownMenuItem(text = { Text("Move to People") }, onClick = { menu = false; messages.firstOrNull { !it.outgoing }?.let { vm.moveSender(it, app.smsorganizer.domain.Cats.PEOPLE) } })
                        DropdownMenuItem(text = { Text("Move to Junk") }, onClick = { menu = false; messages.firstOrNull { !it.outgoing }?.let { vm.junkSender(it); vm.closeThread() } })
                        val muted = ref.core in s.mutedSenders
                        DropdownMenuItem(text = { Text(if (muted) "Unmute notifications" else "Mute notifications") }, onClick = { menu = false; vm.toggleMute(ref.core) })
                        DropdownMenuItem(text = { Text("Delete conversation") }, onClick = { menu = false; vm.requestDelete(messages.map { it.id }) })
                        // Always last: opens every list, including the ones you create later.
                        DropdownMenuItem(text = { Text("Move conversation to…") }, onClick = { menu = false; moveAll = true })
                    }
                },
            )
        },
        bottomBar = {
            if (canReply) Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Row(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(8.dp), verticalAlignment = Alignment.Bottom) {
                    OutlinedTextField(draft, { draft = it }, placeholder = { Text("Text message") }, modifier = Modifier.weight(1f), maxLines = 5,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), shape = RoundedCornerShape(24.dp))
                    Spacer(Modifier.width(6.dp))
                    SendButton(vm, actions, draft.isNotBlank(), messages.firstOrNull { !it.outgoing && it.subscriptionId >= 0 }?.subscriptionId ?: -1) { sub -> if (vm.send(address, draft, sub)) draft = "" }
                }
            } else Surface(color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                Text("This sender can't receive replies.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.navigationBarsPadding().padding(16.dp))
            }
        },
    ) { pad ->
        if (messages.isEmpty()) {
            Box(Modifier.padding(pad).fillMaxSize(), contentAlignment = Alignment.Center) { Text("No messages yet. Write the first one below.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        } else LazyColumn(Modifier.padding(pad).fillMaxSize(), state = listState, contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(messages, key = { it.id }) { m ->
                val masked = vm.isMasked(m)
                Column(Modifier.fillMaxWidth(), horizontalAlignment = if (m.outgoing) Alignment.End else Alignment.Start) {
                    // Mine: solid accent with a squared corner at the tail. Theirs: raised card. Both have a soft shadow.
                    val mine = m.outgoing
                    Surface(
                        shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp, bottomStart = if (mine) 18.dp else 4.dp, bottomEnd = if (mine) 4.dp else 18.dp),
                        color = if (mine) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
                        contentColor = if (mine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                        shadowElevation = app.smsorganizer.ui.theme.shadowDp(app.smsorganizer.ui.theme.LocalShadow.current), modifier = Modifier.widthIn(max = 300.dp),
                    ) {
                        Column(Modifier.combinedClickable(onClick = {}, onLongClick = { if (!masked) rowMenu = m }).padding(horizontal = 12.dp, vertical = 8.dp)) {
                            Text(if (masked) "Locked message. Unlock in the Inbox." else m.body)
                            if (!masked) m.otp?.let { code -> TextButton(onClick = { copySensitive(ctx, code, s.clipboardClearSec); vm.note.value = "Code copied." }, contentPadding = PaddingValues(0.dp)) { Text("Copy code $code", color = if (mine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary) } }
                        }
                    }
                    Text(formatTime(m.timestamp, s.use24Hour) + (simsNow.firstOrNull { it.subId == m.subscriptionId }?.takeIf { simsNow.size >= 2 }?.let { " · SIM ${it.slot + 1}" } ?: "") + if (mine) when (m.sendStatus) { 1 -> " · Sending…"; 2 -> " · Sent"; 3 -> " · Delivered"; -1 -> " · Failed"; else -> "" } else "",
                        style = MaterialTheme.typography.labelSmall, color = if (mine && m.sendStatus == -1) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
                    if (mine && m.sendStatus == -1) Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(m.sendError ?: "Not sent.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.widthIn(max = 220.dp))
                        TextButton(onClick = { vm.retrySend(m) }) { Text("Retry") }
                    }
                    if (mine && m.sendStatus == 2 && m.sendError != null) Text(m.sendError, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
                }
            }
        }
    }

    rowMenu?.let { m ->
        AlertDialog(onDismissRequest = { rowMenu = null }, title = { Text("Message") },
            text = {
                Column {
                    // Long-press a word in the text to select just a part of it, then use the phone's Copy button.
                    androidx.compose.foundation.text.selection.SelectionContainer { Text(m.body) }
                    Text("Long-press the text to select part of it.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp))
                    TextButton(onClick = { val c = ctx.getSystemService(android.content.ClipboardManager::class.java); c?.setPrimaryClip(android.content.ClipData.newPlainText("sms", m.body)); rowMenu = null }) { Text("Copy all text") }
                    if (!m.outgoing) TextButton(onClick = { vm.addToOtp(m); rowMenu = null }) { Text("Add to OTPs") }
                    TextButton(onClick = { vm.trash(m); rowMenu = null }) { Text("Delete") }
                }
            }, confirmButton = { TextButton(onClick = { rowMenu = null }) { Text("Close") } })
    }
    if (moveAll) AlertDialog(onDismissRequest = { moveAll = false }, title = { Text("Move conversation to") },
        text = { FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { cats.forEach { c -> AssistChip(onClick = { messages.firstOrNull { !it.outgoing }?.let { f -> vm.moveSender(f, c.id) }; moveAll = false }, label = { Text(c.name) }) } } },
        confirmButton = { TextButton(onClick = { moveAll = false }) { Text("Cancel") } })
}
