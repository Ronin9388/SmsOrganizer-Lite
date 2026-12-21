package app.smsorganizer.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.smsorganizer.domain.Cats
import app.smsorganizer.data.notifyMode
import app.smsorganizer.data.Look
import app.smsorganizer.data.MessageEntity
import app.smsorganizer.domain.Section
import app.smsorganizer.domain.SwipeAction
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun InboxScreen(vm: MainViewModel, actions: Actions) {
    val ctx = LocalContext.current
    val s by vm.settings.collectAsStateWithLifecycle()
    val perf by vm.perf.collectAsStateWithLifecycle()
    val tabs by vm.tabKeys.collectAsStateWithLifecycle()
    val selected by vm.selected.collectAsStateWithLifecycle()
    val messages by vm.messages.collectAsStateWithLifecycle()
    val query by vm.query.collectAsStateWithLifecycle()
    val newCount by vm.newCount.collectAsStateWithLifecycle()
    val unread by vm.unreadPerTab.collectAsStateWithLifecycle()
    val note by vm.note.collectAsStateWithLifecycle()
    val cats by vm.catMap.collectAsStateWithLifecycle()
    val names by vm.contactNames.collectAsStateWithLifecycle()
    val photos by vm.contactPhotos.collectAsStateWithLifecycle()
    val askDismissed by vm.askDismissed.collectAsStateWithLifecycle()
    val allCats by vm.categories.collectAsStateWithLifecycle()
    var tabMenu by remember { mutableStateOf<TabKey?>(null) }
    val access by vm.access.collectAsStateWithLifecycle()
    val selecting by vm.selecting.collectAsStateWithLifecycle()
    val picked by vm.selectedIds.collectAsStateWithLifecycle()
    val unlocked by vm.unlocked.collectAsStateWithLifecycle()
    val ios = s.look == Look.IOS
    val sel = if (selected in tabs) selected else TabKey.New
    var pinFor by remember { mutableStateOf<MessageEntity?>(null) }
    var showAdd by remember { mutableStateOf(false) }
    var showMove by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    // Contact names load once into memory (cheap), so they show in every performance mode as soon as the permission is there.
    LaunchedEffect(access.contacts, s.showContactNames) { if (access.contacts && s.showContactNames && names.isEmpty()) vm.reloadContacts() }
    val tabState = rememberLazyListState()
    LaunchedEffect(sel, tabs) { val i = tabs.indexOf(sel); if (i >= 0) tabState.animateScrollToItem(i) }
    fun stepTab(by: Int) { val i = tabs.indexOf(sel); tabs.getOrNull(i + by)?.let { vm.select(it) } }

    BackHandler(enabled = selecting) { vm.clearSelection() }
    // A status line disappears by itself after a few seconds.
    LaunchedEffect(note) { if (note != null) { delay(5_000); if (vm.note.value == note) vm.note.value = null } }

    val gate = when (sel) { TabKey.Junk, TabKey.Archive -> Section.JUNK_LOG; TabKey.Pending -> Section.PENDING; else -> null }
    val inArchive = sel == TabKey.Archive
    val previewLines = if (s.previewLines > 0) s.previewLines else perf.previewLines

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().tabSwipe(onNext = { stepTab(1) }, onPrevious = { stepTab(-1) })) {
        if (selecting) {
            // ---- selection bar: select all + the actions for the picked messages ----
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { vm.clearSelection() }) { Icon(Icons.Outlined.Close, "Cancel") }
                Text("${picked.size} selected", style = MaterialTheme.typography.titleMedium, maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(horizontal = 4.dp))
                // Only select all, pin and delete stay on the bar; everything else is under the three dots.
                IconButton(onClick = { vm.selectAll() }) { Icon(Icons.Outlined.SelectAll, "Select all") }
                if (inArchive) IconButton(onClick = { vm.bulkRestore() }) { Icon(Icons.Outlined.Restore, "Restore") }
                else IconButton(onClick = { vm.bulkPin() }) { Icon(Icons.Outlined.PushPin, "Pin / unpin") }
                IconButton(onClick = { vm.bulkDelete() }) { Icon(Icons.Outlined.Delete, "Delete") }
                Box {
                    IconButton(onClick = { more = true }) { Icon(Icons.Outlined.MoreVert, "More") }
                    DropdownMenu(more, { more = false }, modifier = Modifier.widthIn(min = 180.dp, max = 300.dp)) {
                        DropdownMenuItem(text = { Text("Mark as read") }, onClick = { more = false; vm.bulkMarkRead(true) })
                        DropdownMenuItem(text = { Text("Mark as unread") }, onClick = { more = false; vm.bulkMarkRead(false) })
                        DropdownMenuItem(text = { Text("Move to Junk") }, onClick = { more = false; vm.bulkToJunk() })
                        DropdownMenuItem(text = { Text("Move to People") }, onClick = { more = false; vm.bulkMoveTo(Cats.PEOPLE, onlyThis = !s.moveWholeSender) })
                        // Last: opens the picker with every list, including ones you create later, and Archive.
                        DropdownMenuItem(text = { Text("Move conversation to…") }, onClick = { more = false; showMove = true })
                    }
                }
            }
        } else {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(if (ios) "Messages" else "Inbox", fontSize = if (ios) 28.sp else 22.sp, fontWeight = if (ios) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.weight(1f))
                IconButton(onClick = { vm.showOtpList() }) { Icon(Icons.Outlined.Key, "Recent codes") }
                IconButton(onClick = { vm.enterSelectMode() }) { Icon(Icons.Outlined.SelectAll, "Select") }
            }
        }

        if (!access.hasSmsAccess) {
            Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), shape = RoundedCornerShape(12.dp)) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("This app isn't your default SMS app, so it can't receive or send messages.", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                    TextButton(onClick = actions.requestRole) { Text("Fix") }
                    TextButton(onClick = actions.openAppInfo) { Text("Help") }
                }
            }
        }

        TextField(
            value = query, onValueChange = { vm.query.value = it }, singleLine = true,
            placeholder = { Text("Search on this device") }, leadingIcon = { Icon(Icons.Outlined.Search, null) },
            shape = RoundedCornerShape(if (ios) 10.dp else 28.dp),
            colors = TextFieldDefaults.colors(
                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer, unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            LazyRow(Modifier.weight(1f), state = tabState, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(tabs) { t ->
                    val on = t == sel
                    val shape = RoundedCornerShape(if (ios) 16.dp else 20.dp)
                    // Tap = open the tab. Long-press = open it and select everything in it.
                    Box {
                        Surface(shape = shape, color = if (on) MaterialTheme.colorScheme.primary else Color.Transparent,
                            contentColor = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            border = if (on) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.clip(shape).combinedClickable(onClick = { vm.select(t) }, onLongClick = { tabMenu = t })) {
                            Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(t.label(), maxLines = 1, softWrap = false, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, style = MaterialTheme.typography.labelLarge)
                                val n = unread[t.id()] ?: 0
                                if (n > 0) {
                                    Spacer(Modifier.width(6.dp))
                                    // Unread counter: filled circle that contrasts with the tab, so it reads on both selected and unselected tabs.
                                    // Fixed height so the tab never grows; a pill that stays round for one digit and widens for 99+.
                                    Surface(shape = RoundedCornerShape(9.dp), color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                                        contentColor = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.height(18.dp).widthIn(min = 18.dp)) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(if (n > 99) "99+" else n.toString(), maxLines = 1, softWrap = false, fontSize = 11.sp, lineHeight = 11.sp, fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 5.dp))
                                        }
                                    }
                                }
                            }
                        }
                        DropdownMenu(tabMenu == t, { tabMenu = null }, modifier = Modifier.widthIn(min = 180.dp, max = 300.dp)) {
                            DropdownMenuItem(text = { Text(if (s.listBySender) "Show every message (by time)" else "Group by sender") }, onClick = { tabMenu = null; vm.update { copy(listBySender = !listBySender) } })
                            DropdownMenuItem(text = { Text("Select everything") }, onClick = { tabMenu = null; vm.selectAllIn(t) })
                            DropdownMenuItem(text = { Text("Pin all in this tab") }, onClick = { tabMenu = null; vm.pinAllIn(t, true) })
                            DropdownMenuItem(text = { Text("Unpin all in this tab") }, onClick = { tabMenu = null; vm.pinAllIn(t, false) })
                            DropdownMenuItem(text = { Text("Mark all read") }, onClick = { tabMenu = null; vm.markAllReadIn(t) })
                            if (t is TabKey.Cat) {
                                val nm = s.notifyMode(t.id) ?: if (cats[t.id]?.actions?.contains(app.smsorganizer.domain.CatAction.SILENCE) == true) "OFF" else "ON"
                                DropdownMenuItem(text = { Text(when (nm) { "OFF" -> "Pop-ups: Off (tap to change)"; "PRIORITY" -> "Pop-ups: Priority (tap to change)"; else -> "Pop-ups: Normal (tap to change)" }) }, onClick = {
                                    tabMenu = null; vm.setNotifyMode(t.id, when (nm) { "ON" -> "PRIORITY"; "PRIORITY" -> "OFF"; else -> "ON" })
                                })
                                val locked = t.id in s.tabLocked
                                DropdownMenuItem(text = { Text(if (locked) "Unlock tab position" else "Lock tab position") }, onClick = {
                                    tabMenu = null; vm.update { copy(tabLocked = if (locked) tabLocked - t.id else tabLocked + t.id) }
                                })
                            }
                        }
                    }
                }
            }
            IconButton(onClick = { showAdd = true }) { Icon(Icons.Outlined.Add, "Add list") }
        }

        val body: @Composable () -> Unit = {
            Column(Modifier.fillMaxSize()) {
                if (s.pipeline.aiEnabled && perf.keywordAiOnArrival) {
                    val n = messages.count { it.suggestedCategoryId != null && !vm.isMasked(it) }
                    if (n > 0) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("AI has $n suggestion${if (n == 1) "" else "s"}. Tap a chip to accept.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (sel == TabKey.New && s.askRepeated && !selecting && query.isBlank()) {
                    // A number you never sorted that keeps writing: ask once where it belongs, then it goes there by itself.
                    val group = remember(messages, askDismissed) {
                        messages.asSequence().filter { it.source == "DEFAULT" && !it.outgoing && !it.locked && it.senderCore !in askDismissed }
                            .groupBy { it.senderCore }.values.firstOrNull { it.size >= 2 }
                    }
                    group?.let { g ->
                        val first = g.first()
                        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                            Column(Modifier.padding(12.dp)) {
                                Text("Where should these go?", style = MaterialTheme.typography.titleSmall)
                                Text("${names[first.senderCore] ?: first.sender} sent ${g.size} messages", style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 6.dp)) {
                                    allCats.forEach { c -> AssistChip(onClick = { vm.fileSender(first, c.id) }, label = { Text(c.name, maxLines = 1) }) }
                                    TextButton(onClick = { vm.dismissAsk(first.senderCore) }) { Text("Not now") }
                                }
                            }
                        }
                    }
                }
                val hint = if (query.isNotBlank()) "Searching all lists, including Junk and Archive." else when (sel) {
                    TabKey.New -> "All unread messages. Long-press a tab to select all, pin all and more."
                    TabKey.Junk -> "Junk: handled automatically. Swipe or select to rescue or delete."
                    TabKey.Archive -> "Archived messages. Swipe right to restore."
                    TabKey.Pending -> "Strict Sender Control is on. Unknown senders wait here until you approve them."
                    else -> null
                }
                (note ?: hint)?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
                if (messages.isEmpty()) {
                    Text(if (query.isBlank()) "Nothing here." else "No matches.", color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(32.dp))
                } else {
                    val grouped = s.listBySender && query.isBlank()
                    val rows = remember(messages, grouped) {
                        if (!grouped) messages.map { SenderRow(it, listOf(it.id), if (it.seen) 0 else 1) }
                        else messages.groupBy { it.senderCore }.values.map { g -> SenderRow(g.first(), g.map { it.id }, g.count { !it.seen }) }
                    }
                    LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 88.dp)) {
                        items(rows, key = { it.rep.id }) { row ->
                            val m = row.rep; val gids = row.ids; val many = grouped && gids.size > 1
                            val masked = m.locked && vm.pinSet && !unlocked
                            // Swipe actions: the Archive tab has fixed restore/delete swipes; everywhere else they come from Settings.
                            val right = if (inArchive) null else s.swipeRight
                            val left = if (inArchive) null else s.swipeLeft
                            val swipeOn = !masked && !selecting
                            SwipeRow(
                                enabledRight = swipeOn && (inArchive || right != SwipeAction.NONE),
                                enabledLeft = swipeOn && (inArchive || left != SwipeAction.NONE),
                                rightIcon = if (inArchive) Icons.Outlined.Restore else swipeIcon(s.swipeRight),
                                leftIcon = if (inArchive) Icons.Outlined.Delete else swipeIcon(s.swipeLeft),
                                onRight = { if (inArchive) { if (many) vm.restoreMany(gids) else vm.restore(m) } else if (many) vm.swipeGroup(s.swipeRight, m, gids, row.unread, s.swipeRightList) else vm.swipe(s.swipeRight, m, s.swipeRightList) },
                                onLeft = { if (inArchive) { if (many) vm.requestDelete(gids) else vm.trash(m) } else if (many) vm.swipeGroup(s.swipeLeft, m, gids, row.unread, s.swipeLeftList) else vm.swipe(s.swipeLeft, m, s.swipeLeftList) },
                            ) {
                                MessageRow(
                                    m, cats[m.categoryId], sel, masked,
                                    title = if (s.showContactNames) names[m.senderCore] ?: m.sender else m.sender,
                                    suggestedName = m.suggestedCategoryId?.let { cats[it]?.name },
                                    previewLines = previewLines, compact = s.compactRows, use24h = s.use24Hour,
                                    selected = gids.all { it in picked }, selecting = selecting,
                                    groupCount = if (many) gids.size else 1, groupUnread = row.unread,
                                    onOpen = { if (selecting) { if (many) vm.toggleSelectMany(gids) else vm.toggleSelect(m.id) } else if (masked) pinFor = m else if (many) vm.tapGroup(m, gids, sel) else vm.tap(m, sel) },
                                    onLongPress = { if (masked) pinFor = m else if (many) { if (selecting) vm.toggleSelectMany(gids) else vm.startSelectionMany(gids) } else if (selecting) vm.toggleSelect(m.id) else vm.startSelection(m.id) },
                                    onCopy = { copySensitive(ctx, it, s.clipboardClearSec); vm.note.value = if (s.clipboardClearSec > 0) "Code copied. It clears from the clipboard in ${s.clipboardClearSec} seconds." else "Code copied." },
                                    onAllow = { vm.approve(m) }, onAcceptSuggestion = { vm.acceptSuggestion(m) },
                                    photo = if (s.showPhotos) photos[m.senderCore] else null,
                                )
                            }
                            if (ios) HorizontalDivider(Modifier.padding(start = 64.dp), color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            }
        }
        if (gate != null) PinGate(vm, gate, body) else body()
    }
    // The round "+" every messaging app has: start a new conversation.
    if (!selecting) FloatingActionButton(onClick = { vm.composeOpen.value = true }, shape = androidx.compose.foundation.shape.CircleShape,
        modifier = Modifier.align(Alignment.BottomEnd).padding(16.dp)) { Icon(Icons.Outlined.Add, "New message") }
    }

    pinFor?.let { PinDialog(vm, onDismiss = { pinFor = null }, onOk = { pinFor = null }) }
    if (showAdd) {
        var name by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { showAdd = false }, title = { Text("New list") },
            text = { Column { OutlinedTextField(name, { name = it }, label = { Text("List name") }, singleLine = true); Text("Fine-tune its behavior and keywords under Sorting.", style = MaterialTheme.typography.bodySmall) } },
            confirmButton = { TextButton(enabled = name.isNotBlank(), onClick = { vm.quickAddList(name); showAdd = false }) { Text("Add") } },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Cancel") } })
    }
    if (showMove) MoveDialog(vm, defaultOnlyThis = !s.moveWholeSender, canArchive = !inArchive) { showMove = false }
}

/** "Delete for good?" Shown once, over whatever screen is open. */
@Composable
fun DeleteConfirm(vm: MainViewModel) {
    val ids by vm.pendingDelete.collectAsStateWithLifecycle()
    ids?.let { list ->
        AlertDialog(onDismissRequest = { vm.pendingDelete.value = null }, title = { Text("Delete for good?") },
            text = { Text("${list.size} message${if (list.size == 1) "" else "s"} will be erased from this app and, when this is your default SMS app, from the phone. This can't be undone.") },
            confirmButton = { TextButton(onClick = { vm.deleteForever(list); vm.pendingDelete.value = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { vm.pendingDelete.value = null }) { Text("Cancel") } })
    }
}

private fun swipeIcon(a: SwipeAction): ImageVector = when (a) {
    SwipeAction.ARCHIVE -> Icons.Outlined.Archive
    SwipeAction.DELETE -> Icons.Outlined.Delete
    SwipeAction.TOGGLE_READ -> Icons.Outlined.MarkEmailRead
    SwipeAction.PIN -> Icons.Outlined.PushPin
    SwipeAction.JUNK -> Icons.Outlined.Block
    SwipeAction.OTP -> Icons.Outlined.Key
    SwipeAction.MOVE_TO_LIST -> Icons.Outlined.Folder
    SwipeAction.NONE -> Icons.Outlined.Close
}

/** A row you can swipe either way. The row always springs back; the action itself changes the data. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SwipeRow(
    enabledRight: Boolean, enabledLeft: Boolean, rightIcon: ImageVector, leftIcon: ImageVector,
    onRight: () -> Unit, onLeft: () -> Unit, content: @Composable () -> Unit,
) {
    val right by rememberUpdatedState(onRight)
    val left by rememberUpdatedState(onLeft)
    val state = rememberSwipeToDismissBoxState(confirmValueChange = { v ->
        when (v) { SwipeToDismissBoxValue.StartToEnd -> right(); SwipeToDismissBoxValue.EndToStart -> left(); else -> {} }
        false
    })
    SwipeToDismissBox(
        state = state, enableDismissFromStartToEnd = enabledRight, enableDismissFromEndToStart = enabledLeft,
        backgroundContent = {
            val toRight = state.dismissDirection == SwipeToDismissBoxValue.StartToEnd
            val active = state.dismissDirection != SwipeToDismissBoxValue.Settled
            Box(Modifier.fillMaxSize().background(if (active) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent).padding(horizontal = 20.dp),
                contentAlignment = if (toRight) Alignment.CenterStart else Alignment.CenterEnd) {
                if (active) Icon(if (toRight) rightIcon else leftIcon, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
            }
        },
        content = { Box(Modifier.background(MaterialTheme.colorScheme.background)) { content() } },
    )
}

/** Move the picked messages to a list. By default everything from the same sender moves along with them. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun MoveDialog(vm: MainViewModel, defaultOnlyThis: Boolean, canArchive: Boolean, onDismiss: () -> Unit) {
    val cats by vm.categories.collectAsStateWithLifecycle()
    var always by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text("Move conversation to") },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    cats.forEach { c -> AssistChip(onClick = { vm.bulkMoveConversation(c.id, always); onDismiss() }, label = { Text(c.name) }) }
                    if (canArchive) AssistChip(onClick = { vm.bulkArchive(); onDismiss() }, label = { Text("Archive") })
                }
                Text("Every conversation with the same sender number moves too.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                ToggleRow("Always for these senders", "Creates a rule you can edit under Sorting", always) { always = it }
            }
        },
    )
}

/** One row of the inbox: a single message, or (grouped by sender) the latest message plus every loaded id of that sender. */
private data class SenderRow(val rep: MessageEntity, val ids: List<Long>, val unread: Int)
