package app.nestle.home.ui

import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.nestle.home.R

@Composable
fun RoomsScreen(
    state: UiState,
    onOpen: (String) -> Unit,
    onAddRoom: (String) -> Boolean,
    onBack: () -> Unit,
) {
    var adding by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(32.dp)) {
        ScreenHeader("Rooms", onBack)
        LazyVerticalGrid(
            columns = GridCells.Fixed(4),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            items(state.settings.rooms, key = { it }) { room ->
                val plugs = state.plugs.filter { it.room == room }
                RoomTile(room, plugs) { onOpen(room) }
            }
            item { AddTile("Add room") { adding = true } }
        }
    }
    if (adding) NameDialog("Add room", "", "Add", onAddRoom) { adding = false }
}

@Composable
private fun RoomTile(name: String, plugs: List<PlugUi>, onClick: () -> Unit) {
    val on = plugs.count { it.on && it.online }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(32.dp),
        color = if (on > 0) Filament else glass(),
        contentColor = if (on > 0) OnFilament else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.aspectRatio(1f),
    ) {
        Column(Modifier.padding(24.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            Icon(painterResource(R.drawable.ic_rooms), null, Modifier.size(64.dp))
            Spacer(Modifier.height(16.dp))
            Text(name, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            Text(
                when {
                    plugs.isEmpty() -> "No plugs"
                    on == 0 -> "All off"
                    else -> "$on of ${plugs.size} on"
                },
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
}

/** One room: its plugs, and which plugs belong to it. */
@Composable
fun RoomScreen(
    state: UiState,
    room: String,
    onToggle: (String) -> Unit,
    onPlaced: (PlugUi, Boolean) -> Unit,
    onRename: (String) -> Boolean,
    onDelete: () -> Unit,
    onDismissMessage: () -> Unit,
    onBack: () -> Unit,
) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    var renaming by rememberSaveable { mutableStateOf(false) }
    var deleting by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(32.dp)) {
        ScreenHeader(room, onBack) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton({ deleting = true }) { Text("Delete room") }
                OutlinedButton({ renaming = true }) { Text("Rename") }
                Button({ choosing = true }) { Text("Choose plugs") }
            }
        }
        Banner(state, onDismissMessage)
        val plugs = state.plugs.filter { it.room == room }
        if (plugs.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                Text(
                    "No plugs in this room yet. Use Choose plugs to add some.",
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            PlugGrid(plugs, onToggle, Modifier.weight(1f), columns = 4)
        }
    }

    if (choosing) AlertDialog(
        onDismissRequest = { choosing = false },
        title = { Text("Plugs in $room") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (state.plugs.isEmpty()) Text("No plugs found yet.")
                state.plugs.forEach { plug ->
                    val here = plug.room == room
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 56.dp)
                            .toggleable(here, role = Role.Checkbox) { onPlaced(plug, it) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(here, null)
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(plug.name)
                            if (!here && plug.room.isNotEmpty()) {
                                Text("Now in ${plug.room}", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { Button({ choosing = false }) { Text("Done") } },
    )
    if (renaming) NameDialog("Rename room", room, "Rename", onRename) { renaming = false }
    if (deleting) AlertDialog(
        onDismissRequest = { deleting = false },
        title = { Text("Delete $room?") },
        text = { Text("Its plugs stay in the app without a room.") },
        confirmButton = { Button({ deleting = false; onDelete() }) { Text("Delete room") } },
        dismissButton = { TextButton({ deleting = false }) { Text("Cancel") } },
    )
}

@Composable
private fun NameDialog(title: String, initial: String, action: String, onSubmit: (String) -> Boolean, onDismiss: () -> Unit) {
    var name by rememberSaveable { mutableStateOf(initial) }
    var rejected by rememberSaveable { mutableStateOf(false) }
    val submit = { if (onSubmit(name)) onDismiss() else rejected = true }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                name, { name = it.take(30); rejected = false },
                label = { Text("Room name") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (name.isNotBlank()) submit() }),
                isError = rejected,
                supportingText = { if (rejected) Text("You already have a room with that name.") },
            )
        },
        confirmButton = {
            Button({ submit() }, enabled = name.isNotBlank()) { Text(action) }
        },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}
