package com.airmouse

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.airmouse.data.AppPrefs
import com.airmouse.input.GyroController
import com.airmouse.net.AirMouseClient
import com.airmouse.net.ConnectionState
import com.airmouse.ui.screens.*
import com.airmouse.ui.theme.AirMouseTheme
import com.airmouse.ui.theme.LocalIsNothingTheme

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
            var showTools by remember { mutableStateOf(false) }
            var showSettings by remember { mutableStateOf(false) }
            var airMouseActive by remember { mutableStateOf(false) }

            val connState by client.connectionState.collectAsState()
            val config = LocalConfiguration.current
            val isLandscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE

            LaunchedEffect(settings.airMouseSensitivity, settings.airMouseSmoothing) {
                gyro.sensitivity = settings.airMouseSensitivity
                gyro.smoothing = settings.airMouseSmoothing
            }

            LaunchedEffect(airMouseActive) {
                if (airMouseActive) gyro.start() else gyro.stop()
            }

            LaunchedEffect(Unit) {
                client.autoConnectLastIfNeeded()
                handleShareIntent(intent)
            }

            fun toggleOrientation() {
                requestedOrientation = if (isLandscape) {
                    ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                } else {
                    ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                }
            }

            AirMouseTheme(
                themeMode = settings.themeMode,
                colorPreset = settings.colorPreset,
                amoledDark = settings.amoledDark
            ) {
                val isNothing = LocalIsNothingTheme.current
                Scaffold(
                    topBar = {
                        @OptIn(ExperimentalMaterial3Api::class)
                        TopAppBar(
                            modifier = Modifier.heightIn(max = if (isLandscape) 56.dp else 64.dp),
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = MaterialTheme.colorScheme.surface
                            ),
                            title = {
                                Column {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            if (isNothing) "AIRMOUSE" else "AirMouse",
                                            style = MaterialTheme.typography.titleLarge,
                                            maxLines = 1
                                        )
                                        if (isNothing) {
                                            Box(
                                                modifier = Modifier
                                                    .size(8.dp)
                                                    .clip(CircleShape)
                                                    .background(
                                                        if (connState is ConnectionState.Connected) Color(0xFFD71921)
                                                        else MaterialTheme.colorScheme.outline
                                                    )
                                            )
                                        }
                                    }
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
                                        if (isNothing) statusText.uppercase() else statusText,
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
                                IconButton(onClick = { showTools = true }) {
                                    Icon(
                                        Icons.Outlined.Widgets,
                                        contentDescription = "PC Hub & Tools"
                                    )
                                }
                                IconButton(onClick = ::toggleOrientation) {
                                    Icon(
                                        Icons.Outlined.ScreenRotation,
                                        contentDescription = "Rotate screen"
                                    )
                                }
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
                        if (!isLandscape) {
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
                    }
                ) { padding ->
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding)
                    ) {
                        if (isLandscape) {
                            NavigationRail {
                                NavTab.entries.forEach { tab ->
                                    NavigationRailItem(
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

                        Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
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
                    }

                    if (showConnect) {
                        ConnectDialog(client = client, onDismiss = { showConnect = false })
                    }
                    if (showTools) {
                        ToolsSheet(client = client, onDismiss = { showTools = false })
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

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShareIntent(intent)
    }

    private fun handleShareIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND) return
        if (intent.type == "text/plain") {
            val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
            if (sharedText.startsWith("http://", true) || sharedText.startsWith("https://", true)) {
                client.openUrlOnPc(sharedText)
            } else if (sharedText.isNotEmpty()) {
                client.sendClipboardToPc(sharedText)
            }
        } else {
            val uri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }
            if (uri != null) client.sendFileToPc(uri)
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
