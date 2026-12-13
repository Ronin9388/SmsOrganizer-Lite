package app.smsorganizer.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SimCard
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.smsorganizer.sms.Sims

/**
 * Which SIM sends this text. Shows nothing on a single-SIM phone. Before the phone-state permission is given, a SIM button asks for it.
 * [selected] null = automatic (the SIM the conversation uses, otherwise Android's default for texts).
 */
@Composable
fun SimPicker(vm: MainViewModel, actions: Actions, selected: Int?, autoSubId: Int, onSelect: (Int?) -> Unit) {
    val sims by vm.sims.collectAsStateWithLifecycle()
    val granted by vm.simPermission.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.refreshSims() }
    if (!granted) {
        IconButton(onClick = { actions.requestPermissions(arrayOf(Sims.PERMISSION)) }) { Icon(Icons.Outlined.SimCard, "Choose SIM") }
        return
    }
    if (sims.size < 2) return
    var open by remember { mutableStateOf(false) }
    val effective = selected ?: autoSubId.takeIf { id -> sims.any { it.subId == id } } ?: Sims.defaultSms().takeIf { id -> sims.any { it.subId == id } } ?: sims.first().subId
    val cur = sims.firstOrNull { it.subId == effective } ?: sims.first()
    Box {
        AssistChip(onClick = { open = true }, label = { Text("SIM ${cur.slot + 1}", maxLines = 1) }, leadingIcon = { Icon(Icons.Outlined.SimCard, null, Modifier.size(18.dp)) })
        DropdownMenu(open, { open = false }) {
            sims.forEach { sim -> DropdownMenuItem(text = { Text(sim.label) }, onClick = { open = false; onSelect(sim.subId) }) }
        }
    }
}
