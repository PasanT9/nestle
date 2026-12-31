package app.nestle.home.ui

import android.text.format.DateFormat
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.nestle.home.R
import kotlinx.coroutines.delay
import java.util.Date
import kotlin.math.roundToInt

/** Every plug, with the clock and totals alongside. */
@Composable
fun DashboardScreen(
    state: UiState,
    dayPart: DayPart,
    wifiConnected: Boolean,
    onToggle: (String) -> Unit,
    onSetAll: (Boolean) -> Unit,
    onRefresh: () -> Unit,
    onSettings: () -> Unit,
    onDismissMessage: () -> Unit,
    onAddPlug: () -> Unit,
    onVacuum: () -> Unit,
    onBack: () -> Unit,
) {
    Row(Modifier.fillMaxSize().padding(32.dp), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
        Column(Modifier.width(320.dp).fillMaxHeight()) {
            Greeting(dayPart)
            Spacer(Modifier.weight(1f))
            Summary(state)
            // With a single plug its card already does this.
            if (state.plugs.size > 1) AllButtons(state, onSetAll)
        }
        Column(Modifier.weight(1f).fillMaxHeight()) {
            ScreenHeader("Utilities", onBack) {
                StatusText(state)
                WifiIcon(wifiConnected)
                // New plugs show up by themselves; this only names one and places it.
                RoundButton(onAddPlug) { Icon(painterResource(R.drawable.ic_add), "Add plug", Modifier.size(26.dp)) }
                Spacer(Modifier.width(12.dp))
                RoundButton(onRefresh, enabled = !state.loading) {
                    if (state.loading) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    else Icon(painterResource(R.drawable.ic_refresh), "Refresh", Modifier.size(26.dp))
                }
                Spacer(Modifier.width(12.dp))
                RoundButton(onSettings) { Icon(painterResource(R.drawable.ic_settings), "Settings", Modifier.size(26.dp)) }
            }
            Banner(state, onDismissMessage)
            PlugGrid(state.plugs, onToggle, Modifier.weight(1f), vacuum = state.vacuum, onVacuum = onVacuum)
        }
    }
}

@Composable
private fun StatusText(state: UiState) {
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(Modifier.padding(end = 16.dp), horizontalAlignment = Alignment.End) {
        if (state.updatedAt > 0) {
            val time = DateFormat.getTimeFormat(LocalContext.current).format(Date(state.updatedAt))
            Text("Updated $time", color = muted)
        }
        if (state.settings.demoMode) Text("Demo mode", color = muted)
    }
}

@Composable
private fun Summary(state: UiState) {
    if (state.plugs.isEmpty()) return
    val online = state.plugs.filter { it.online }
    val on = online.count { it.on }
    val watts = online.mapNotNull { plug -> plug.powerWatts?.takeIf { plug.on } }.sum().roundToInt()
    val reports = online.any { it.powerWatts != null }
    Surface(shape = RoundedCornerShape(28.dp), color = glass(), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(24.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(if (reports) "$watts" else "$on", fontSize = 56.sp, lineHeight = 60.sp, fontWeight = FontWeight.Light)
                Text(
                    if (reports) " W" else " of ${state.plugs.size}",
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            Text(
                when {
                    !reports -> "plugs switched on"
                    on == 0 -> "Everything is off"
                    state.plugs.size == 1 -> "being used now"
                    else -> "being used by $on of ${state.plugs.size} plugs"
                },
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun AllButtons(state: UiState, onSetAll: (Boolean) -> Unit) {
    val online = state.plugs.filter { it.online }
    val free = online.isNotEmpty() && online.none { it.busy }
    Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        FilledTonalButton({ onSetAll(false) }, Modifier.weight(1f).height(64.dp), enabled = free) {
            Text("All off", style = MaterialTheme.typography.titleLarge)
        }
        Button({ onSetAll(true) }, Modifier.weight(1f).height(64.dp), enabled = free) {
            Text("All on", style = MaterialTheme.typography.titleLarge)
        }
    }
}

