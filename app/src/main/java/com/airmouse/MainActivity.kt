package com.airmouse

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.airmouse.data.AppPrefs
import com.airmouse.data.AppSettings
import com.airmouse.input.GyroController
import com.airmouse.net.AirMouseClient
import com.airmouse.net.ConnectionState
import com.airmouse.ui.screens.*
import com.airmouse.ui.theme.AirMouseTheme

private enum class NavTab(val label: String, val icon: ImageVector) {
    Trackpad("Track", Icons.Outlined.TouchApp),
    Keyboard("Keys", Icons.Outlined.Keyboard),
    Media("Media", Icons.Outlined.PlayCircle),
    Gamepad("Pad", Icons.Outlined.SportsEsports),
    Desk("Desk", Icons.Outlined.SpaceDashboard),
    Custom("Custom", Icons.Outlined.DashboardCustomize)
}

class MainActivity : ComponentActivity() {
    private lateinit var prefs: AppPrefs
    private lateinit var client: AirMouseClient
    private lateinit var gyro: GyroController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        prefs = AppPrefs(applicationContext)
        client = AirMouseClient(applicationContext, prefs)
        gyro = GyroController(applicationContext) { dx, dy ->
            client.moveMouse(dx, dy)
        }

        val initialSettings = prefs.loadSettings()
        gyro.sensitivity = initialSettings.airMouseSensitivity
        gyro.smoothing = initialSettings.airMouseSmoothing

        setContent {
            var settings by remember { mutableStateOf(initialSettings) }
            var currentTab by remember { mutableStateOf(NavTab.Trackpad) }
            var showConnect by remember { mutableStateOf(false) }
            var showSettings by remember { mutableStateOf(false) }
            var airMouseActive by remember { mutableStateOf(false) }

            val connState by client.connectionState.collectAsState()

            LaunchedEffect(settings.airMouseSensitivity, settings.airMouseSmoothing) {
                gyro.sensitivity = settings.airMouseSensitivity
                gyro.smoothing = settings.airMouseSmoothing
            }

            LaunchedEffect(airMouseActive) {
                if (airMouseActive) gyro.start() else gyro.stop()
            }

            LaunchedEffect(Unit) {
                client.autoConnectLastIfNeeded()
            }

            AirMouseTheme(
                themeMode = settings.themeMode,
                colorPreset = settings.colorPreset,
                amoledDark = settings.amoledDark
            ) {
                Scaffold(
                    topBar = {
                        @OptIn(ExperimentalMaterial3Api::class)
                        TopAppBar(
                            title = {
                                Column {
                                    Text("AirMouse", maxLines = 1)
                                    val statusText = when (val s = connState) {
                                        is ConnectionState.Connected -> {
                                            val ping = s.latencyMs?.let { " · ${it}ms" } ?: ""
                                            "Connected to ${s.host.serverName}$ping"
                                        }
                                        is ConnectionState.Connecting -> "Connecting to ${s.host}…"
                                        is ConnectionState.Error -> s.message
                                        ConnectionState.Disconnected -> "Not connected"
                                    }
                                    Text(
                                        statusText,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (connState is ConnectionState.Connected)
                                            MaterialTheme.colorScheme.tertiary
                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            },
                            actions = {
                                FilledTonalIconButton(onClick = { showConnect = true }) {
                                    Icon(
                                        if (connState is ConnectionState.Connected) Icons.Outlined.Wifi
                                        else Icons.Outlined.WifiOff,
                                        contentDescription = "Connect to PC"
                                    )
                                }
                                IconButton(onClick = { showSettings = true }) {
                                    Icon(Icons.Outlined.Settings, contentDescription = "Settings")
                                }
                            }
                        )
                    },
                    bottomBar = {
                        NavigationBar {
                            NavTab.entries.forEach { tab ->
                                NavigationBarItem(
                                    selected = currentTab == tab,
                                    onClick = {
                                        if (currentTab != tab) {
                                            client.sendReleaseAll()
                                            currentTab = tab
                                        }
                                    },
                                    icon = { Icon(tab.icon, contentDescription = tab.label) },
                                    label = { Text(tab.label, maxLines = 1) }
                                )
                            }
                        }
                    }
                ) { padding ->
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding)
                    ) {
                        when (currentTab) {
                            NavTab.Trackpad -> TrackpadScreen(
                                client = client,
                                settings = settings,
                                airMouseActive = airMouseActive,
                                gyroAvailable = gyro.isAvailable,
                                onToggleAirMouse = { airMouseActive = !airMouseActive },
                                onRecenterAirMouse = { gyro.recenter() },
                                onOpenSettings = { showSettings = true }
                            )
                            NavTab.Keyboard -> KeyboardScreen(
                                client = client,
                                hapticsEnabled = settings.hapticFeedback
                            )
                            NavTab.Media -> MediaPresenterScreen(
                                client = client,
                                hapticsEnabled = settings.hapticFeedback,
                                airMouseActive = airMouseActive,
                                gyroAvailable = gyro.isAvailable,
                                onToggleAirMouse = { airMouseActive = !airMouseActive },
                                onRecenterAirMouse = { gyro.recenter() }
                            )
                            NavTab.Gamepad -> GamepadScreen(
                                client = client,
                                hasGamepadDriver = (connState as? ConnectionState.Connected)?.hasGamepadDriver
                            )
                            NavTab.Desk -> DeskScreen(
                                client = client,
                                prefs = prefs,
                                hapticsEnabled = settings.hapticFeedback
                            )
                            NavTab.Custom -> CustomLayoutScreen(
                                client = client,
                                prefs = prefs,
                                hapticsEnabled = settings.hapticFeedback
                            )
                        }
                    }

                    if (showConnect) {
                        ConnectDialog(client = client, onDismiss = { showConnect = false })
                    }
                    if (showSettings) {
                        SettingsDialog(
                            settings = settings,
                            onUpdate = { next ->
                                settings = next
                                prefs.saveSettings(next)
                            },
                            onDismiss = { showSettings = false }
                        )
                    }
                }
            }
        }
    }

    override fun onStop() {
        gyro.stop()
        client.sendReleaseAll()
        super.onStop()
    }

    override fun onDestroy() {
        gyro.stop()
        client.destroy()
        super.onDestroy()
    }
}
