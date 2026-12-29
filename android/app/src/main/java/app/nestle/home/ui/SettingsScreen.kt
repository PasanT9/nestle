package app.nestle.home.ui

import android.text.format.DateFormat
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import app.nestle.home.R
import app.nestle.home.data.BackendUrl
import app.nestle.home.data.Customization
import app.nestle.home.data.ThemeChoice
import java.util.Date

@Composable
fun SettingsScreen(
    state: UiState,
    hasToken: Boolean,
    onBack: () -> Unit,
    onDemoMode: (Boolean) -> Unit,
    onSaveConnection: (url: String, token: String) -> Unit,
    onCustomize: (String, Customization) -> Unit,
    onTheme: (ThemeChoice) -> Unit,
    onScreenTimeout: (Int) -> Unit,
    onRefresh: () -> Unit,
    onDiagnostics: () -> Unit,
) {
    Column(Modifier.fillMaxSize().imePadding()) {
        Box(Modifier.padding(start = 32.dp, top = 32.dp, end = 32.dp)) { ScreenHeader("Settings", onBack) }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 40.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 840.dp).fillMaxWidth().padding(bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                Connection(state, hasToken, onDemoMode, onSaveConnection, onRefresh, onDiagnostics)
                Section("Plugs") {
                    if (state.plugs.isEmpty()) Text("No plugs found yet.")
                    state.plugs.forEach { plug ->
                        key(plug.id) {
                            PlugEditor(
                                plug.originalName,
                                state.settings.customizations[plug.id] ?: Customization(),
                                state.settings.rooms,
                            ) { onCustomize(plug.id, it) }
                        }
                    }
                }
                Section("Theme") {
                    Choices(ThemeChoice.entries, state.settings.theme, { it.name }, onTheme)
                }
                Section("Keep the screen on") {
                    Choices(
                        listOf(0, 5, 15, 30),
                        state.settings.keepScreenOnMinutes,
                        { if (it == 0) "Always" else "$it minutes" },
                        onScreenTimeout,
                    )
                    Text("After this long without a touch, the tablet's own screen timeout applies.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Section("API usage") { Usage(state) }
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            content()
        }
    }
}

@Composable
private fun <T> Choices(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { index, option ->
            SegmentedButton(
                selected = option == selected,
                onClick = { onSelect(option) },
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
                modifier = Modifier.height(56.dp),
            ) { Text(label(option)) }
        }
    }
}

@Composable
private fun Connection(
    state: UiState,
    hasToken: Boolean,
    onDemoMode: (Boolean) -> Unit,
    onSave: (String, String) -> Unit,
    onRefresh: () -> Unit,
    onDiagnostics: () -> Unit,
) = Section("Connection") {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Demo mode with three simulated plugs", Modifier.weight(1f))
        Switch(state.settings.demoMode, onDemoMode)
    }
    var url by rememberSaveable { mutableStateOf(state.settings.backendUrl) }
    var token by remember { mutableStateOf("") }
    val valid = BackendUrl.normalize(url)
    OutlinedTextField(
        url, { url = it },
        label = { Text("Backend address") },
        placeholder = { Text("192.168.1.20:8080") },
        singleLine = true,
        isError = url.isNotBlank() && valid == null,
        supportingText = { if (url.isNotBlank() && valid == null) Text("Use https, or an address on your home network.") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
        token, { token = it },
        label = { Text(if (hasToken) "Access token (saved, type to replace)" else "Access token") },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        modifier = Modifier.fillMaxWidth(),
    )
    val unsaved = !state.settings.demoMode && connectionChanged(url, token, state.settings.backendUrl)
    if (unsaved) Text("Save the connection before testing it.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button({ onSave(valid!!, token); token = "" }, enabled = valid != null && (hasToken || token.isNotBlank())) { Text("Save connection") }
        OutlinedButton(onDiagnostics, enabled = !unsaved) { Text("Test connection") }
        OutlinedButton(onRefresh, enabled = !state.loading) { Text("Refresh now") }
    }
    state.diagnostics?.let {
        Text(it.message, color = if (it.ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
        if (it.lastSuccessAt > 0) Text("Last successful contact: ${time(it.lastSuccessAt)}")
    }
    if (state.updatedAt > 0) Text("Plug states last read: ${time(state.updatedAt)}", color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun time(millis: Long): String {
    val context = LocalContext.current
    return DateFormat.getMediumDateFormat(context).format(Date(millis)) + ", " + DateFormat.getTimeFormat(context).format(Date(millis))
}

@Composable
private fun Usage(state: UiState) {
    val usage = state.usage
    if (usage == null) {
        Text("Usage appears after the first successful refresh.")
        return
    }
    if (state.settings.demoMode) Text("Simulated. Demo mode makes no Tuya calls.", color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text("${usage.calls} of ${usage.quota} calls used in ${usage.month} (${usage.percent}%)")
    LinearProgressIndicator(
        progress = { if (usage.quota > 0) (usage.calls.toFloat() / usage.quota).coerceIn(0f, 1f) else 0f },
        color = if (usage.nearQuota) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        modifier = Modifier.fillMaxWidth().height(10.dp),
    )
    Text("The backend counts its own calls, so this is an estimate of what Tuya records.", color = MaterialTheme.colorScheme.onSurfaceVariant)
}
