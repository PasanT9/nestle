package app.nestle.home.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.nestle.home.R

/** The first screen: the time, and the two ways into the plugs. */
@Composable
fun HomeScreen(
    state: UiState,
    dayPart: DayPart,
    wifiConnected: Boolean,
    onUtilities: () -> Unit,
    onRooms: () -> Unit,
    onSettings: () -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(32.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Box(Modifier.weight(1f)) { Greeting(dayPart) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                WifiIcon(wifiConnected)
                RoundButton(onSettings) { Icon(painterResource(R.drawable.ic_settings), "Settings", Modifier.size(26.dp)) }
            }
        }
        Row(
            Modifier.weight(1f).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(32.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val on = state.plugs.count { it.on && it.online }
            val plugs = if (state.plugs.size == 1) "1 plug" else "${state.plugs.size} plugs"
            val rooms = state.settings.rooms.size
            // Say why there is nothing to count, rather than showing zero.
            val unread = state.updatedAt == 0L && state.plugs.isEmpty()
            val detail = when {
                unread && state.readFailed -> "Not connected"
                unread -> "Connecting"
                else -> "$plugs, $on on"
            }
            HomeTile(R.drawable.ic_bolt, "Utilities", detail, onUtilities)
            HomeTile(
                R.drawable.ic_rooms,
                "Rooms",
                when (rooms) {
                    0 -> "No rooms yet"
                    1 -> "1 room"
                    else -> "$rooms rooms"
                },
                onRooms,
            )
        }
    }
}

@Composable
private fun HomeTile(icon: Int, title: String, detail: String, onClick: () -> Unit) {
    Surface(onClick, Modifier.size(320.dp), shape = RoundedCornerShape(40.dp), color = glass()) {
        Column(Modifier.padding(32.dp), Arrangement.Center, Alignment.CenterHorizontally) {
            Icon(painterResource(icon), null, Modifier.size(96.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(24.dp))
            Text(title, style = MaterialTheme.typography.headlineMedium)
            Text(detail, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
