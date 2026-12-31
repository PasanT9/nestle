package app.nestle.home

import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Bundle
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import app.nestle.home.data.BackendController
import app.nestle.home.data.BackendUrl
import app.nestle.home.data.Customization
import app.nestle.home.data.DemoController
import app.nestle.home.data.NotConfiguredController
import app.nestle.home.data.PrefsSettingsStore
import app.nestle.home.data.ThemeChoice
import app.nestle.home.data.TokenStore
import app.nestle.home.ui.nextReadDelay
import app.nestle.home.ui.AddPlugDialog
import app.nestle.home.ui.DashboardScreen
import app.nestle.home.ui.HomeScreen
import app.nestle.home.ui.RoomScreen
import app.nestle.home.ui.RoomsScreen
import app.nestle.home.ui.DashboardViewModel
import app.nestle.home.ui.NestleTheme
import app.nestle.home.ui.SettingsScreen
import app.nestle.home.ui.VacuumScreen
import app.nestle.home.ui.SkyBackground
import app.nestle.home.ui.rememberDayPart
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.delay

private enum class Screen { Home, Utilities, Rooms, Room, Settings, Vacuum }

class MainActivity : ComponentActivity() {
    private val touches = MutableStateFlow(0L)

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) touches.value = event.eventTime
        return super.dispatchTouchEvent(event)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // The system bars come back after dialogs and the keyboard, so hide them again.
        if (hasFocus) WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val settingsStore = PrefsSettingsStore(applicationContext)
        val tokens = TokenStore(applicationContext)
        setContent {
            val viewModel: DashboardViewModel = viewModel(
                factory = viewModelFactory {
                    initializer {
                        DashboardViewModel(settingsStore) { settings ->
                            val url = BackendUrl.normalize(settings.backendUrl)
                            when {
                                settings.demoMode -> DemoController()
                                url == null -> NotConfiguredController
                                else -> BackendController(url, tokens::read)
                            }
                        }
                    }
                },
            )
            val state by viewModel.state.collectAsStateWithLifecycle()
            var screen by rememberSaveable { mutableStateOf(Screen.Home) }
            var beforeSettings by rememberSaveable { mutableStateOf(Screen.Home) }
            var room by rememberSaveable { mutableStateOf("") }
            var addingPlug by rememberSaveable { mutableStateOf(false) }
            var hasToken by remember { mutableStateOf(tokens.read().isNotEmpty()) }
            val dark = when (state.settings.theme) {
                ThemeChoice.System -> isSystemInDarkTheme()
                ThemeChoice.Light -> false
                ThemeChoice.Dark -> true
            }
            LaunchedEffect(dark) {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            // Reads when the app comes to the front, then slowly while it stays there, because a
            // wall tablet may not be resumed for days. About 3,000 calls a month if never closed.
            val lifecycle = LocalLifecycleOwner.current.lifecycle
            LaunchedEffect(viewModel, lifecycle) {
                lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    var wait = nextReadDelay(failed = false, previous = 0)
                    while (true) {
                        viewModel.refresh().join()
                        wait = nextReadDelay(viewModel.state.value.readFailed, wait)
                        delay(wait)
                    }
                }
            }
            KeepScreenOn(state.settings.keepScreenOnMinutes)

            NestleTheme(dark) {
                val dayPart = rememberDayPart()
                SkyBackground(dayPart, dark) {
                  Surface(Modifier.fillMaxSize(), color = Color.Transparent, contentColor = MaterialTheme.colorScheme.onSurface) {
                    val back = {
                        screen = when (screen) {
                            Screen.Settings -> beforeSettings
                            Screen.Room -> Screen.Rooms
                            Screen.Vacuum -> Screen.Utilities
                            else -> Screen.Home
                        }
                    }
                    val openSettings = { beforeSettings = screen; screen = Screen.Settings }
                    BackHandler(screen != Screen.Home) { back() }
                    val wifi = rememberWifiConnected()
                    Crossfade(screen, Modifier.displayCutoutPadding(), label = "screen") { shown ->
                        when (shown) {
                            Screen.Home -> HomeScreen(
                                state = state,
                                dayPart = dayPart,
                                wifiConnected = wifi,
                                onUtilities = { screen = Screen.Utilities },
                                onRooms = { screen = Screen.Rooms },
                                onSettings = openSettings,
                            )
                            Screen.Utilities -> {
                              if (state.vacuum != null) WatchVacuum(viewModel, everyMs = 30_000)
                              DashboardScreen(
                                state = state,
                                dayPart = dayPart,
                                wifiConnected = wifi,
                                onToggle = viewModel::toggle,
                                onSetAll = viewModel::setAll,
                                onRefresh = { viewModel.refresh(force = true) },
                                onSettings = openSettings,
                                onDismissMessage = viewModel::dismissMessage,
                                onAddPlug = { addingPlug = true },
                                onVacuum = { screen = Screen.Vacuum },
                                onBack = back,
                            )
                            }
                            Screen.Vacuum -> {
                                WatchVacuum(viewModel, everyMs = 5_000)
                                VacuumScreen(
                                    state = state,
                                    dayPart = dayPart,
                                    wifiConnected = wifi,
                                    onAction = viewModel::vacuumCommand,
                                    onToggleRoom = viewModel::toggleVacuumRoom,
                                    onDismissMessage = viewModel::dismissMessage,
                                    onBack = back,
                                )
                            }
                            Screen.Rooms -> RoomsScreen(
                                state = state,
                                onOpen = { room = it; screen = Screen.Room },
                                onAddRoom = viewModel::addRoom,
                                onBack = back,
                            )
                            Screen.Room -> RoomScreen(
                                state = state,
                                room = room,
                                onToggle = viewModel::toggle,
                                onPlaced = { plug, here ->
                                    val saved = state.settings.customizations[plug.id] ?: Customization()
                                    viewModel.customize(plug.id, saved.copy(room = if (here) room else ""))
                                },
                                onRename = { name -> viewModel.renameRoom(room, name).also { if (it) room = name.trim() } },
                                onDelete = { screen = Screen.Rooms; viewModel.deleteRoom(room) },
                                onDismissMessage = viewModel::dismissMessage,
                                onBack = back,
                            )
                            Screen.Settings -> SettingsScreen(
                                state = state,
                                hasToken = hasToken,
                                onBack = back,
                                onDemoMode = { on -> viewModel.updateSettings { it.copy(demoMode = on) } },
                                onSaveConnection = { url, token ->
                                    if (token.isNotBlank()) tokens.write(token.trim())
                                    hasToken = tokens.read().isNotEmpty()
                                    viewModel.updateSettings { it.copy(backendUrl = url) }
                                    viewModel.reconnect()
                                },
                                onCustomize = viewModel::customize,
                                onTheme = { choice -> viewModel.updateSettings { it.copy(theme = choice) } },
                                onScreenTimeout = { minutes -> viewModel.updateSettings { it.copy(keepScreenOnMinutes = minutes) } },
                                onRefresh = { viewModel.refresh(force = true) },
                                onDiagnostics = viewModel::runDiagnostics,
                            )
                        }
                    }
                    if (addingPlug) AddPlugDialog(
                        state = state,
                        onCheckAgain = { viewModel.refresh(force = true) },
                        onAdd = viewModel::customize,
                        onDismiss = { addingPlug = false },
                    )
                  }
                }
            }
        }
    }

    /** Reading the vacuum is local and free, so keep it current while it is on screen. */
    @Composable
    private fun WatchVacuum(viewModel: DashboardViewModel, everyMs: Long) {
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        LaunchedEffect(viewModel, lifecycle) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    viewModel.refreshVacuum().join()
                    delay(everyMs)
                }
            }
        }
    }

    @Composable
    private fun KeepScreenOn(minutes: Int) {
        LaunchedEffect(minutes) {
            // Restarts the countdown on every touch.
            touches.collectLatest {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                if (minutes > 0) {
                    delay(minutes * 60_000L)
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }
        }
    }

    @Composable
    private fun rememberWifiConnected(): Boolean {
        var connected by remember { mutableStateOf(false) }
        DisposableEffect(Unit) {
            val manager = getSystemService(ConnectivityManager::class.java)
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                    connected = capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                }

                override fun onLost(network: Network) {
                    connected = false
                }
            }
            manager.registerDefaultNetworkCallback(callback)
            onDispose { manager.unregisterNetworkCallback(callback) }
        }
        return connected
    }
}
