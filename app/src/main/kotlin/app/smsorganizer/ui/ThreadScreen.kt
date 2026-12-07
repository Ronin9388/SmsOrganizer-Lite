package app.smsorganizer.ui

import androidx.activity.compose.BackHandler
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
fun ThreadScreen(vm: MainViewModel, ref: ThreadRef) {
    val ctx = LocalContext.current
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
    var junkAsk by remember { mutableStateOf(false) }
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
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem(text = { Text("Move whole conversation to a list") }, onClick = { menu = false; moveAll = true })
                        DropdownMenuItem(text = { Text("Add to People") }, onClick = { menu = false; messages.firstOrNull { !it.outgoing }?.let { vm.addPersonFrom(it) } })
                        DropdownMenuItem(text = { Text("Approve sender") }, onClick = { menu = false; messages.firstOrNull { !it.outgoing }?.let { vm.approve(it) } })
                        DropdownMenuItem(text = { Text("Junk this sender and stop notifications") }, onClick = { menu = false; junkAsk = true })
                        DropdownMenuItem(text = { Text("Move conversation to Trash") }, onClick = {
                            menu = false
                            val ids = messages.map { it.id }
                            vm.selectedIds.value = ids.toSet(); vm.bulkTrash(); vm.closeThread()
                        })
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
                    FilledIconButton(enabled = draft.isNotBlank(), onClick = { if (vm.send(address, draft)) draft = "" }) { Icon(Icons.AutoMirrored.Outlined.Send, "Send") }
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
                    Text(formatTime(m.timestamp, s.use24Hour), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp))
                }
            }
        }
    }

    rowMenu?.let { m ->
        AlertDialog(onDismissRequest = { rowMenu = null }, title = { Text("Message") },
            text = {
                Column {
                    TextButton(onClick = { val c = ctx.getSystemService(android.content.ClipboardManager::class.java); c?.setPrimaryClip(android.content.ClipData.newPlainText("sms", m.body)); rowMenu = null }) { Text("Copy text") }
                    if (!m.outgoing) TextButton(onClick = { vm.addToOtp(m); rowMenu = null }) { Text("Add to OTPs") }
                    TextButton(onClick = { vm.trash(m); rowMenu = null }) { Text("Delete (to Trash)") }
                }
            }, confirmButton = { TextButton(onClick = { rowMenu = null }) { Text("Close") } })
    }
    if (junkAsk) AlertDialog(onDismissRequest = { junkAsk = false }, title = { Text("Junk this sender and stop notifications") },
        text = { Text("Every message from this sender moves to Junk, new ones go there too, and no more notifications from it. You can undo it by moving them back or deleting the \"Always\" rule.") },
        confirmButton = { TextButton(onClick = { messages.firstOrNull { !it.outgoing }?.let { vm.junkSender(it) }; junkAsk = false; vm.closeThread() }) { Text("Continue") } },
        dismissButton = { TextButton(onClick = { junkAsk = false }) { Text("Cancel") } })
    if (moveAll) AlertDialog(onDismissRequest = { moveAll = false }, title = { Text("Move conversation to") },
        text = { FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { cats.forEach { c -> AssistChip(onClick = { messages.firstOrNull { !it.outgoing }?.let { f -> vm.moveSender(f, c.id) }; moveAll = false }, label = { Text(c.name) }) } } },
        confirmButton = { TextButton(onClick = { moveAll = false }) { Text("Cancel") } })
}
