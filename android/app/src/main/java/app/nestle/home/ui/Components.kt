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
import app.nestle.home.data.Vacuum
import kotlinx.coroutines.delay
import java.util.Date
import kotlin.math.roundToInt

/** Square plug cards, three to a row, then the vacuum if there is one. */
@Composable
internal fun PlugGrid(
    plugs: List<PlugUi>,
    onToggle: (String) -> Unit,
    modifier: Modifier = Modifier,
    columns: Int = 3,
    vacuum: Vacuum? = null,
    onVacuum: () -> Unit = {},
) {
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(400)
        ready = true
    }
    LazyVerticalGrid(
        columns = GridCells.Fixed(columns),
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
        modifier = modifier,
    ) {
        items(plugs, key = { it.id }) { PlugCard(it, Modifier.aspectRatio(1f)) { if (ready) onToggle(it.id) } }
        if (vacuum != null) item(key = "vacuum") { VacuumCard(vacuum, Modifier.aspectRatio(1f), onVacuum) }
    }
}

@Composable
internal fun AddTile(label: String, onClick: () -> Unit) {
    val outline = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(32.dp),
        color = Color.Transparent,
        border = BorderStroke(2.dp, outline),
        modifier = Modifier.aspectRatio(1f),
    ) {
        Column(verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(painterResource(R.drawable.ic_add), null, Modifier.size(48.dp))
            Text(label, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 12.dp))
        }
    }
}

/** Heading of every screen below the home screen. */
@Composable
internal fun ScreenHeader(title: String, onBack: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        RoundButton(onBack) { Icon(painterResource(R.drawable.ic_back), "Back", Modifier.size(26.dp)) }
        Text(title, style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 16.dp))
        actions()
    }
}

@Composable
internal fun WifiIcon(connected: Boolean) = Icon(
    painterResource(if (connected) R.drawable.ic_wifi else R.drawable.ic_wifi_off),
    contentDescription = if (connected) "Wi-Fi connected" else "Wi-Fi not connected",
    tint = if (connected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error,
    modifier = Modifier.padding(end = 16.dp).size(26.dp),
)

@Composable
internal fun Greeting(dayPart: DayPart) {
    var now by remember { mutableStateOf(Date()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = Date()
            delay(1000 - System.currentTimeMillis() % 1000)
        }
    }
    val context = LocalContext.current
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column {
        Text(dayPart.greeting, style = MaterialTheme.typography.headlineSmall, color = muted)
        Text(
            DateFormat.getTimeFormat(context).format(now),
            // "12:00 PM" is too wide for the side panel at full size.
            fontSize = if (DateFormat.is24HourFormat(context)) 92.sp else 64.sp,
            lineHeight = 100.sp,
            fontWeight = FontWeight.Thin,
            maxLines = 1,
            softWrap = false,
            style = LocalTextStyle.current.copy(fontFeatureSettings = "tnum"),
        )
        Text(
            DateFormat.format(DateFormat.getBestDateTimePattern(LocalLocale.current.platformLocale, "EEEEdMMMM"), now).toString(),
            style = MaterialTheme.typography.titleLarge,
            color = muted,
        )
    }
}

@Composable
internal fun RoundButton(onClick: () -> Unit, enabled: Boolean = true, content: @Composable () -> Unit) {
    Surface(onClick, Modifier.size(56.dp), enabled, CircleShape, glass()) {
        Box(contentAlignment = Alignment.Center) { content() }
    }
}

/** A translucent surface that lets the sky show through. */
@Composable
internal fun glass() = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.62f)

@Composable
internal fun Banner(state: UiState, onDismiss: () -> Unit) {
    val usage = state.usage?.takeIf { it.nearQuota }
    if (usage == null && state.message == null) return
    Column(Modifier.padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (usage != null) {
            Notice("This month's Tuya API calls are at ${usage.percent}% of your ${usage.quota} quota.", null)
        }
        state.message?.let { Notice(it, onDismiss) }
    }
}

@Composable
private fun Notice(text: String, onDismiss: (() -> Unit)?) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(start = 20.dp, end = 8.dp).heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, Modifier.weight(1f))
            if (onDismiss != null) TextButton(onDismiss) { Text("Dismiss") }
        }
    }
}

/** A square glass card that glows like a lit lamp when what it stands for is on. */
@Composable
internal fun GlowCard(
    lit: Boolean,
    modifier: Modifier,
    interaction: MutableInteractionSource,
    dimmed: Boolean = false,
    body: @Composable ColumnScope.() -> Unit,
) {
    val glow by animateFloatAsState(if (lit) 1f else 0f, tween(500), label = "glow")
    val content by animateColorAsState(if (lit) OnFilament else MaterialTheme.colorScheme.onSurface, tween(500), label = "content")
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.975f else 1f, label = "press")

    Surface(
        color = glass(),
        contentColor = content,
        shape = RoundedCornerShape(32.dp),
        border = BorderStroke(1.dp, Color.White.copy(alpha = if (lit) 0.5f else 0.14f)),
        modifier = Modifier.graphicsLayer { scaleX = scale; scaleY = scale }.then(modifier),
    ) {
        Box(
            Modifier.fillMaxSize().drawBehind {
                drawRect(Brush.verticalGradient(listOf(Color(0xFFFFDC7A), Color(0xFFFF9D4D))), alpha = glow)
            },
        ) {
            Column(
                Modifier.fillMaxSize().padding(20.dp).alpha(if (dimmed) 0.5f else 1f),
                horizontalAlignment = Alignment.CenterHorizontally,
                content = body,
            )
        }
    }
}

/** The icon at the top of a card. */
@Composable
internal fun IconChip(icon: Int) = Box(
    Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(LocalContentColor.current.copy(alpha = 0.1f)),
    Alignment.Center,
) { Icon(painterResource(icon), null, Modifier.size(28.dp)) }

/** The whole card is the switch. */
@Composable
internal fun PlugCard(plug: PlugUi, modifier: Modifier, onToggle: () -> Unit) {
    val lit = plug.on && plug.online
    val interaction = remember { MutableInteractionSource() }
    GlowCard(
        lit,
        modifier.toggleable(
            value = plug.on,
            interactionSource = interaction,
            indication = null,
            enabled = !plug.busy,
            role = Role.Switch,
            onValueChange = { onToggle() },
        ),
        interaction,
        dimmed = !plug.online,
    ) {
        val content = LocalContentColor.current
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconChip(plug.icon.drawable)
            if (plug.room.isNotBlank()) {
                Text(
                    plug.room,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 14.dp),
                )
            }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), Alignment.Center) {
            RingButton(lit, minOf(maxWidth, maxHeight, 140.dp)) { size ->
                if (plug.busy) CircularProgressIndicator(Modifier.size(size * 0.22f), color = content, strokeWidth = 3.dp)
                else Icon(painterResource(R.drawable.ic_power), null, Modifier.size(size * 0.24f))
            }
        }
        Text(plug.name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        val power = plug.powerWatts?.takeIf { lit }?.let { " at ${it.roundToInt()} W" }.orEmpty()
        Text(
            when {
                !plug.online -> "Offline"
                plug.on -> "On$power"
                else -> "Off"
            },
            style = MaterialTheme.typography.titleMedium,
            color = content.copy(alpha = 0.75f),
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

/** A round button inside two soft rings, which brighten when the card is lit. */
@Composable
internal fun RingButton(lit: Boolean, size: Dp, center: @Composable (Dp) -> Unit) {
    val content = LocalContentColor.current
    val face by animateColorAsState(if (lit) Color(0xFFFFF7E6) else content.copy(alpha = 0.08f), tween(500), label = "face")
    Box(Modifier.size(size).background(content.copy(alpha = 0.04f), CircleShape).padding(size * 0.09f)) {
        Box(Modifier.fillMaxSize().background(content.copy(alpha = 0.06f), CircleShape).padding(size * 0.09f)) {
            Box(Modifier.fillMaxSize().background(face, CircleShape), Alignment.Center) { center(size) }
        }
    }
}
