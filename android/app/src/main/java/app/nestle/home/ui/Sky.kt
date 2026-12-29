package app.nestle.home.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.delay
import java.util.Calendar

/** The part of the day, which sets the greeting and the colour of the sky behind the app. */
enum class DayPart(val greeting: String) {
    Morning("Good morning"), Afternoon("Good afternoon"), Evening("Good evening"), Night("Good night");

    companion object {
        fun at(hour: Int) = when (hour) {
            in 5..11 -> Morning
            in 12..16 -> Afternoon
            in 17..20 -> Evening
            else -> Night
        }
    }
}

@Composable
fun rememberDayPart(): DayPart {
    fun now() = DayPart.at(Calendar.getInstance().get(Calendar.HOUR_OF_DAY))
    var part by remember { mutableStateOf(now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            part = now()
        }
    }
    return part
}

private fun sky(part: DayPart, dark: Boolean): Pair<Color, Color> = when (part) {
    DayPart.Morning -> if (dark) Color(0xFF33294A) to Color(0xFF0E1826) else Color(0xFFFFE3CF) to Color(0xFFD9EBF7)
    DayPart.Afternoon -> if (dark) Color(0xFF173A58) to Color(0xFF0D1520) else Color(0xFFC9E4F8) to Color(0xFFF1F4F6)
    DayPart.Evening -> if (dark) Color(0xFF44223F) to Color(0xFF10142A) else Color(0xFFE6D8F3) to Color(0xFFFFE0C7)
    DayPart.Night -> if (dark) Color(0xFF141C40) to Color(0xFF080C16) else Color(0xFFD5DBF1) to Color(0xFFEFF0F7)
}

@Composable
fun SkyBackground(part: DayPart, dark: Boolean, content: @Composable BoxScope.() -> Unit) {
    val (from, to) = sky(part, dark)
    val top by animateColorAsState(from, tween(1500), label = "skyTop")
    val bottom by animateColorAsState(to, tween(1500), label = "skyBottom")
    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(top, bottom))), content = content)
}
