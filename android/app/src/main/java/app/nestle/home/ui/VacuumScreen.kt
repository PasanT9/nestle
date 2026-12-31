package app.nestle.home.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.nestle.home.R
import app.nestle.home.data.Vacuum
import app.nestle.home.data.VacuumAction
import app.nestle.home.data.VacuumRoom

private fun stateLabel(vacuum: Vacuum) =
    if (vacuum.reachable) vacuum.state.replaceFirstChar { it.uppercase() } else "Not reachable"

/** The line under the card's title, such as "100%, docked". */
fun vacuumSummary(vacuum: Vacuum): String = when {
    !vacuum.reachable -> stateLabel(vacuum)
    vacuum.battery == null -> stateLabel(vacuum)
    else -> "${vacuum.battery}%, ${vacuum.state}"
}

/** Whether a button makes sense for what the vacuum is doing. */
fun vacuumAllows(vacuum: Vacuum, action: VacuumAction, busy: Boolean): Boolean = when {
    busy || !vacuum.reachable -> false
    action == VacuumAction.Start -> vacuum.state != "cleaning"
    // "busy" covers codes we don't know, and stopping must stay possible.
    action == VacuumAction.Pause -> vacuum.state in setOf("cleaning", "returning", "busy")
    else -> vacuum.state != "docked" && vacuum.state != "returning"
}

/** Whether this is what the vacuum is doing now, which lights its button. */
fun vacuumDoing(vacuum: Vacuum, action: VacuumAction): Boolean = vacuum.reachable && vacuum.state == when (action) {
    VacuumAction.Start -> "cleaning"
    VacuumAction.Pause -> "paused"
    VacuumAction.Dock -> "returning"
}

private val VacuumAction.icon
    get() = when (this) {
        VacuumAction.Start -> R.drawable.ic_play
        VacuumAction.Pause -> R.drawable.ic_pause
        VacuumAction.Dock -> R.drawable.ic_dock
    }

/** Opens the controls. It switches nothing itself. It glows while the vacuum is out working. */
@Composable
internal fun VacuumCard(vacuum: Vacuum, modifier: Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    GlowCard(
        lit = vacuum.reachable && (vacuum.state == "cleaning" || vacuum.state == "returning"),
        modifier = modifier.clickable(interaction, indication = null, role = Role.Button, onClick = onClick),
        interaction = interaction,
        dimmed = !vacuum.reachable,
    ) {
        IconChip(R.drawable.ic_vacuum)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
            RingButton(vacuumDoing(vacuum, VacuumAction.Start), minOf(maxWidth, maxHeight, 140.dp)) {
                Text(
                    vacuum.battery?.takeIf { vacuum.reachable }?.let { "$it%" } ?: "--",
                    style = MaterialTheme.typography.titleLarge,
                )
            }
        }
        Text("Vacuum", style = MaterialTheme.typography.titleLarge)
        Text(
            stateLabel(vacuum),
            style = MaterialTheme.typography.titleMedium,
            color = LocalContentColor.current.copy(alpha = 0.75f),
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

/** Laid out like Utilities: the clock and the reading alongside, square cards to press. */
@Composable
fun VacuumScreen(
    state: UiState,
    dayPart: DayPart,
    wifiConnected: Boolean,
    onAction: (VacuumAction) -> Unit,
    onToggleRoom: (Int) -> Unit,
    onDismissMessage: () -> Unit,
    onBack: () -> Unit,
) {
    Row(Modifier.fillMaxSize().padding(32.dp), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
        Column(Modifier.width(320.dp).fillMaxHeight()) {
            Greeting(dayPart)
            Spacer(Modifier.weight(1f))
            state.vacuum?.let { VacuumReading(it) }
        }
        Column(Modifier.weight(1f).fillMaxHeight()) {
            ScreenHeader("Vacuum", onBack) { WifiIcon(wifiConnected) }
            Banner(state, onDismissMessage)
            val vacuum = state.vacuum
            if (vacuum == null) {
                Text(
                    if (state.vacuumChecked) "No vacuum is set up on the backend." else "Checking the vacuum…",
                    style = MaterialTheme.typography.titleLarge,
                )
                return@Column
            }
            // Rooms only matter for a new clean.
            val choosing = vacuum.reachable && !state.vacuumBusy && vacuum.state != "cleaning" && vacuum.state != "paused"
            if (vacuum.rooms.isNotEmpty()) RoomPicker(vacuum.rooms, state.vacuumRooms, choosing, vacuum.state, onToggleRoom)
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                VacuumAction.entries.forEach { action ->
                    ActionCard(
                        action,
                        lit = vacuumDoing(vacuum, action),
                        enabled = vacuumAllows(vacuum, action, state.vacuumBusy),
                        modifier = Modifier.weight(1f).aspectRatio(1f),
                    ) { onAction(action) }
                }
            }
        }
    }
}

@Composable
private fun ActionCard(action: VacuumAction, lit: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    GlowCard(
        lit = lit,
        modifier = modifier.clickable(interaction, indication = null, enabled = enabled, role = Role.Button, onClick = onClick),
        interaction = interaction,
        // What is happening now stays bright even though pressing it again would do nothing.
        dimmed = !enabled && !lit,
    ) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
            RingButton(lit, minOf(maxWidth, maxHeight, 140.dp)) { size ->
                Icon(painterResource(action.icon), null, Modifier.size(size * 0.24f))
            }
        }
        Text(action.name, style = MaterialTheme.typography.titleLarge)
    }
}

/** Lit cards are the rooms to clean, numbered by the order they were picked. */
@Composable
private fun RoomPicker(rooms: List<VacuumRoom>, chosen: List<Int>, enabled: Boolean, doing: String, onToggle: (Int) -> Unit) {
    Text(
        when {
            doing == "cleaning" -> "Rooms can be picked after this clean."
            doing == "paused" -> "Start resumes this clean."
            chosen.isEmpty() -> "Whole home. Tap rooms to clean only those."
            chosen.size == 1 -> "1 room"
            else -> "${chosen.size} rooms, in the order picked"
        },
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 12.dp),
    )
    Column(Modifier.padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        rooms.chunked(4).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                row.forEach { room ->
                    val order = chosen.indexOf(room.id) + 1
                    val interaction = remember { MutableInteractionSource() }
                    GlowCard(
                        lit = order > 0,
                        modifier = Modifier.weight(1f).height(104.dp).toggleable(
                            value = order > 0,
                            interactionSource = interaction,
                            indication = null,
                            enabled = enabled,
                            role = Role.Checkbox,
                            onValueChange = { onToggle(room.id) },
                        ),
                        interaction = interaction,
                        dimmed = !enabled,
                    ) {
                        Box(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
                            Text(
                                if (order > 0 && chosen.size > 1) "$order. ${room.name}" else room.name,
                                style = MaterialTheme.typography.titleLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/** The battery and state, in the same panel that Utilities uses for watts. */
@Composable
private fun VacuumReading(vacuum: Vacuum) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Surface(shape = RoundedCornerShape(28.dp), color = glass(), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(24.dp)) {
            val battery = vacuum.battery?.takeIf { vacuum.reachable }
            if (battery != null) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("$battery", fontSize = 56.sp, lineHeight = 60.sp, fontWeight = FontWeight.Light)
                    Text(" %", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(bottom = 8.dp))
                }
            }
            Text(stateLabel(vacuum), style = MaterialTheme.typography.titleMedium, color = muted)
            vacuum.error?.takeIf { !vacuum.reachable }?.let {
                Text(it, color = muted, modifier = Modifier.padding(top = 8.dp))
            }
            Text("Cleans: vacuum then mop, strong suction, water level 3.", color = muted, modifier = Modifier.padding(top = 8.dp))
        }
    }
}
