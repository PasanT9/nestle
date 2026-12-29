package app.nestle.home.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.nestle.home.data.Customization
import app.nestle.home.data.PlugIcon

/** Name, room and icon of one plug. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlugEditor(
    originalName: String,
    value: Customization,
    rooms: List<String>,
    iconsPerRow: Int = Int.MAX_VALUE,
    onChange: (Customization) -> Unit,
) {
    // Held here so the cursor doesn't jump while the change makes its way back.
    var name by remember { mutableStateOf(value.name) }
    val current by rememberUpdatedState(value)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(originalName, style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
            name, { name = it.take(40); onChange(current.copy(name = name)) },
            label = { Text("Name") },
            placeholder = { Text(originalName) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        if (rooms.isEmpty()) {
            Text("Create a room on the Rooms screen to place this plug.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                (listOf("") + rooms).forEach { room ->
                    FilterChip(
                        selected = value.room == room,
                        onClick = { onChange(current.copy(name = name, room = room)) },
                        label = { Text(room.ifEmpty { "No room" }) },
                        modifier = Modifier.height(48.dp),
                    )
                }
            }
        }
        FlowRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            maxItemsInEachRow = iconsPerRow,
        ) {
            PlugIcon.entries.forEach { icon ->
                FilledIconToggleButton(
                    checked = value.icon == icon,
                    onCheckedChange = { onChange(current.copy(name = name, icon = icon)) },
                    modifier = Modifier.size(52.dp),
                ) {
                    Icon(painterResource(icon.drawable), if (icon == PlugIcon.WaterHeater) "Water heater icon" else "${icon.name} icon")
                }
            }
        }
    }
}

/**
 * Sets up a plug that was paired in Smart Life since the app last saw it. Tuya's cloud
 * cannot pair hardware, so that step stays in Smart Life.
 */
@Composable
fun AddPlugDialog(
    state: UiState,
    onCheckAgain: () -> Unit,
    onAdd: (String, Customization) -> Unit,
    onDismiss: () -> Unit,
) {
    val found = state.plugs.filter { it.isNew }
    var chosenId by remember { mutableStateOf<String?>(null) }
    val chosen = found.firstOrNull { it.id == chosenId }
    var draft by remember { mutableStateOf(Customization()) }
    LaunchedEffect(Unit) { onCheckAgain() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (chosen == null) "Add plug" else "Set up plug") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (chosen != null) {
                    PlugEditor(chosen.originalName, draft, state.settings.rooms, iconsPerRow = 5) { draft = it }
                } else {
                    if (found.isEmpty()) {
                        Text("No new plugs found.")
                    } else {
                        Text("Choose a plug to set up:")
                        found.forEach { plug ->
                            OutlinedButton({ chosenId = plug.id; draft = Customization() }, Modifier.fillMaxWidth().height(56.dp)) {
                                Text(plug.originalName)
                            }
                        }
                    }
                    Text(
                        if (state.settings.demoMode) "Demo mode has only its three simulated plugs."
                        else "To add new hardware, pair it in Smart Life, then make it Controllable in the Tuya console.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onCheckAgain, enabled = !state.loading) { Text("Check again") }
                        if (state.loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    }
                    state.message?.takeIf { state.readFailed }?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            }
        },
        confirmButton = {
            if (chosen != null) Button({ onAdd(chosen.id, draft); onDismiss() }) { Text("Add plug") }
        },
        dismissButton = { TextButton(onDismiss) { Text("Close") } },
    )
}
