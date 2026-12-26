package com.airmouse.ui.screens

import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.airmouse.data.AppPrefs
import com.airmouse.data.PinnedDeskApp
import com.airmouse.net.AirMouseClient
import com.airmouse.net.ConnectionState
import com.airmouse.net.PcAppInfo
import com.airmouse.ui.theme.LocalIsNothingTheme
import kotlin.math.abs

private val DeckTileAccents = listOf(
    Color(0xFF0B57D0), // Google Blue
    Color(0xFF146C2E), // Forest Green
    Color(0xFFB33E2E), // Coral Red
    Color(0xFF5E47B8), // Iris Purple
    Color(0xFF00639B), // Ocean Cyan
    Color(0xFF8A5100), // Amber
    Color(0xFF3B5566), // Graphite Slate
    Color(0xFF8E24AA)  // Plum
)

private fun appInitials(name: String): String {
    val words = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    return when {
        words.isEmpty() -> "?"
        words.size == 1 -> words[0].take(2).uppercase()
        else -> "${words[0][0]}${words[1][0]}".uppercase()
    }
}

private fun decodeIconBitmap(base64: String?): ImageBitmap? {
    if (base64.isNullOrBlank()) return null
    return runCatching {
        val bytes = Base64.decode(base64, Base64.DEFAULT)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    }.getOrNull()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DeskScreen(
    client: AirMouseClient,
    prefs: AppPrefs,
    hapticsEnabled: Boolean
) {
    val haptic = LocalHapticFeedback.current
    val isNothing = LocalIsNothingTheme.current
    val connState by client.connectionState.collectAsState()
    val pcApps by client.pcApps.collectAsState()
    val isLoadingApps by client.isLoadingApps.collectAsState()
    val appIcons by client.appIcons.collectAsState()

    var pinned by remember { mutableStateOf(prefs.loadPinnedDeskApps()) }
    var manageMode by remember { mutableStateOf(false) }
    var showDrawer by remember { mutableStateOf(false) }
    var launchFeedback by remember { mutableStateOf<String?>(null) }

    val isConnected = connState is ConnectionState.Connected

    // Load cached icons immediately and fetch any missing ones when connected
    LaunchedEffect(pinned, isConnected) {
        val ids = pinned.map { it.id }
        client.loadCachedIcons(ids)
        if (isConnected && ids.isNotEmpty()) {
            client.requestAppIcons(ids)
        }
    }

    fun persistPinned(next: List<PinnedDeskApp>) {
        pinned = next
        prefs.savePinnedDeskApps(next)
    }

    fun togglePin(app: PcAppInfo) {
        val exists = pinned.any { it.id == app.id }
        if (exists) {
            persistPinned(pinned.filterNot { it.id == app.id })
        } else {
            val idx = abs(app.name.hashCode()) % DeckTileAccents.size
            persistPinned(pinned + PinnedDeskApp(id = app.id, name = app.name, colorIndex = idx))
            if (isConnected && !appIcons.containsKey(app.id)) {
                client.requestAppIcons(listOf(app.id))
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Desk Header Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "DESK",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.5.sp
                )
                Text(
                    when {
                        launchFeedback != null -> launchFeedback!!
                        pinned.isEmpty() -> "Pin your PC apps for 1-tap launching"
                        else -> "${pinned.size} pinned · Tap a tile to launch on PC"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (launchFeedback != null) MaterialTheme.colorScheme.tertiary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (pinned.isNotEmpty()) {
                FilterChip(
                    selected = manageMode,
                    onClick = { manageMode = !manageMode },
                    label = { Text(if (manageMode) "Done" else "Edit", maxLines = 1) },
                    leadingIcon = {
                        Icon(
                            if (manageMode) Icons.Outlined.Check else Icons.Outlined.Edit,
                            null,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                )
            }

            FilledTonalButton(
                onClick = {
                    if (isConnected) client.requestAppList()
                    showDrawer = true
                },
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Icon(Icons.Outlined.Apps, null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Apps", maxLines = 1)
            }
        }

        // Steam Deck / Stream Deck style tile surface
        val deckShape = RoundedCornerShape(if (isNothing) 16.dp else 26.dp)
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(deckShape)
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                    shape = deckShape
                )
                .padding(12.dp)
        ) {
            val isWide = maxWidth > maxHeight
            val columns = if (isWide) 5 else 3

            if (pinned.isEmpty()) {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(64.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                Icons.Outlined.SpaceDashboard,
                                contentDescription = null,
                                modifier = Modifier.size(32.dp),
                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                    Text(
                        "Your PC Desk is empty",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        if (isConnected) "Pull installed apps from your PC and pin your favorites here."
                        else "Connect to your PC first, then pull installed apps to pin them here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Button(
                        onClick = {
                            if (isConnected) client.requestAppList()
                            showDrawer = true
                        }
                    ) {
                        Icon(Icons.Outlined.Download, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Pull PC Apps", maxLines = 1)
                    }
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(columns),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(pinned, key = { it.id }) { app ->
                        val accent = DeckTileAccents[abs(app.colorIndex) % DeckTileAccents.size]
                        DeckAppTile(
                            app = app,
                            iconBase64 = appIcons[app.id],
                            accent = accent,
                            manageMode = manageMode,
                            onClick = {
                                if (manageMode) {
                                    persistPinned(pinned.filterNot { it.id == app.id })
                                } else {
                                    if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    client.launchPcApp(app.id)
                                    launchFeedback = "Opening ${app.name}…"
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    // Searchable App Drawer Bottom Sheet with real Windows app icons
    if (showDrawer) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        var query by remember { mutableStateOf("") }

        ModalBottomSheet(
            onDismissRequest = { showDrawer = false },
            sheetState = sheetState
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 560.dp)
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "PC App Drawer",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    TextButton(
                        enabled = isConnected && !isLoadingApps,
                        onClick = { client.requestAppList() }
                    ) {
                        Icon(Icons.Outlined.Refresh, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (isLoadingApps) "Syncing…" else "Refresh", maxLines = 1)
                    }
                }

                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(20.dp),
                    leadingIcon = { Icon(Icons.Outlined.Search, null) },
                    placeholder = { Text("Search installed apps…") }
                )

                if (isLoadingApps && pcApps.isEmpty()) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(
                        "Scanning Start Menu apps on your PC…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                val filtered = remember(pcApps, query) {
                    if (query.isBlank()) pcApps
                    else pcApps.filter { it.name.contains(query.trim(), ignoreCase = true) }
                }

                if (!isConnected) {
                    Text(
                        "Not connected to your PC. Tap the Wi-Fi icon in the top bar first.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                } else if (!isLoadingApps && filtered.isEmpty()) {
                    Text(
                        if (pcApps.isEmpty()) "No apps loaded yet. Tap Refresh to pull the list from your PC."
                        else "No apps match \"$query\".",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                } else {
                    val pinnedIds = remember(pinned) { pinned.map { it.id }.toSet() }
                    LazyColumn(
                        modifier = Modifier.weight(1f, fill = false),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(filtered, key = { it.id }) { app ->
                            val isPinned = app.id in pinnedIds
                            val accent = DeckTileAccents[abs(app.name.hashCode()) % DeckTileAccents.size]
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = if (isPinned) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                else MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        togglePin(app)
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    AppBadgeIcon(
                                        name = app.name,
                                        iconBase64 = appIcons[app.id],
                                        accent = accent,
                                        size = 42.dp
                                    )
                                    Text(
                                        app.name,
                                        modifier = Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    IconButton(onClick = { togglePin(app) }) {
                                        Icon(
                                            if (isPinned) Icons.Outlined.PushPin else Icons.Outlined.AddCircleOutline,
                                            contentDescription = if (isPinned) "Unpin" else "Pin to Desk",
                                            tint = if (isPinned) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AppBadgeIcon(
    name: String,
    iconBase64: String?,
    accent: Color,
    size: Dp
) {
    val bmp = remember(iconBase64) { decodeIconBitmap(iconBase64) }
    if (bmp != null) {
        Box(
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLowest),
            contentAlignment = Alignment.Center
        ) {
            Image(
                bitmap = bmp,
                contentDescription = name,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(4.dp)
            )
        }
    } else {
        Box(
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(12.dp))
                .background(accent),
            contentAlignment = Alignment.Center
        ) {
            Text(
                appInitials(name),
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = if (size >= 48.dp) 17.sp else 14.sp
            )
        }
    }
}

@Composable
private fun DeckAppTile(
    app: PinnedDeskApp,
    iconBase64: String?,
    accent: Color,
    manageMode: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .border(
                width = 1.dp,
                color = if (manageMode) MaterialTheme.colorScheme.error.copy(alpha = 0.65f)
                else accent.copy(alpha = 0.35f),
                shape = RoundedCornerShape(22.dp)
            )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            accent.copy(alpha = 0.16f),
                            accent.copy(alpha = 0.03f)
                        )
                    )
                )
                .padding(8.dp)
        ) {
            if (manageMode) {
                Icon(
                    Icons.Outlined.Close,
                    contentDescription = "Remove tile",
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier
                        .size(18.dp)
                        .align(Alignment.TopEnd)
                )
            }
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                AppBadgeIcon(
                    name = app.name,
                    iconBase64 = iconBase64,
                    accent = accent,
                    size = 48.dp
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    app.name,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    lineHeight = 14.sp
                )
            }
        }
    }
}
