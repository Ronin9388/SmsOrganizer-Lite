package app.smsorganizer.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.SimCard
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.smsorganizer.sms.Sims

/**
 * The send button. Tap sends on the automatic SIM (the one the conversation uses, otherwise Android's default).
 * Press and hold shows every SIM; picking one sends right away on that SIM. Single-SIM phones just send.
 * Before the phone-state permission is given, a long press asks for it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SendButton(vm: MainViewModel, actions: Actions, enabled: Boolean, autoSubId: Int, size: Dp = 48.dp, onSend: (subId: Int) -> Unit) {
    val sims by vm.sims.collectAsStateWithLifecycle()
    val granted by vm.simPermission.collectAsStateWithLifecycle()
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(Unit) { vm.refreshSims() }
    var menu by remember { mutableStateOf(false) }
    val bg = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    val fg = if (enabled) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
    val auto = autoSubId.takeIf { id -> sims.any { it.subId == id } } ?: Sims.defaultSms().takeIf { id -> sims.any { it.subId == id } }
    Box {
        Box(
            Modifier.size(size).clip(CircleShape).background(bg).combinedClickable(
                enabled = enabled, onClick = { onSend(-1) },
                onLongClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    if (!granted) actions.requestPermissions(arrayOf(Sims.PERMISSION)) else if (sims.size >= 2) menu = true
                },
            ),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.AutoMirrored.Outlined.Send, "Send", tint = fg) }
        DropdownMenu(menu, { menu = false }) {
            Text("Send with", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            sims.forEach { sim ->
                DropdownMenuItem(
                    text = { Text(sim.label + if (sim.subId == auto) "  ✓" else "") },
                    leadingIcon = { Icon(Icons.Outlined.SimCard, null) },
                    onClick = { menu = false; onSend(sim.subId) },
                )
            }
        }
    }
}
