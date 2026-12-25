package com.airmouse.ui.screens

import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.airmouse.data.AppSettings
import com.airmouse.data.UpdateChecker
import com.airmouse.data.UpdateStatus
import com.airmouse.net.AirMouseClient
import kotlinx.coroutines.launch
import com.airmouse.net.DiscoveredHost
import com.airmouse.net.ProtocolConstants
import com.airmouse.ui.theme.AppIconOption
import com.airmouse.ui.theme.AppIconOptions
import com.airmouse.ui.theme.ColorPresets
import com.airmouse.ui.theme.applyAppIcon
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning

@Composable
fun ConnectDialog(
    client: AirMouseClient,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val discovered by client.discovered.collectAsState()
    val saved by client.savedHosts.collectAsState()
    val discovering by client.isDiscovering.collectAsState()
    val isPairing by client.isPairing.collectAsState()
    val pairError by client.pairingError.collectAsState()

    var manualIp by remember { mutableStateOf("") }
    var selectedIp by remember { mutableStateOf<String?>(null) }
    var selectedName by remember { mutableStateOf<String?>(null) }
    var selectedPort by remember { mutableIntStateOf(ProtocolConstants.TCP_PORT) }
    var pairingCode by remember { mutableStateOf("") }
    var qrError by remember { mutableStateOf<String?>(null) }

    fun startQrScan() {
        qrError = null
        val options = GmsBarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
            .enableAutoZoom()
            .build()
        GmsBarcodeScanning.getClient(context, options)
            .startScan()
            .addOnSuccessListener { barcode ->
                val raw = barcode.rawValue ?: return@addOnSuccessListener
                val uri = Uri.parse(raw)
                val ip = uri.getQueryParameter("ip")
                val code = uri.getQueryParameter("code")
                val port = uri.getQueryParameter("port")?.toIntOrNull() ?: ProtocolConstants.TCP_PORT
                val name = uri.getQueryParameter("name") ?: ip
                if (uri.scheme == "airmouse" && uri.host == "pair" && !ip.isNullOrBlank() && !code.isNullOrBlank()) {
                    selectedIp = ip
                    selectedName = name
                    selectedPort = port
                    pairingCode = code.filter { it.isDigit() }.take(6)
                    client.pairAndConnect(ip, port, pairingCode, onSuccess = onDismiss)
                } else {
                    qrError = "Not a valid AirMouse pairing QR code."
                }
            }
            .addOnFailureListener {
                qrError = "QR scanner unavailable on this device — enter the IP & code manually."
            }
    }

    LaunchedEffect(Unit) {
        client.clearPairingError()
        client.discover()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Outlined.Wifi, null)
                Text(if (selectedIp == null) "Connect to PC" else "Enter pairing code")
            }
        },
        text = {
            if (selectedIp == null) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = ::startQrScan,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Outlined.QrCodeScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Scan QR code on PC")
                    }
                    if (qrError != null) {
                        Text(
                            qrError!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    if (saved.isNotEmpty()) {
                        Text("Saved PCs", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        saved.forEach { host ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        client.connect(host)
                                        onDismiss()
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Outlined.Computer, null, modifier = Modifier.size(20.dp))
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(host.serverName, fontWeight = FontWeight.SemiBold)
                                        Text(host.host, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    IconButton(onClick = { client.removeSavedHost(host.serverId) }) {
                                        Icon(Icons.Outlined.DeleteOutline, "Forget PC", modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Nearby on Wi-Fi", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                        TextButton(onClick = { client.discover() }, enabled = !discovering) {
                            Text(if (discovering) "Scanning…" else "Rescan")
                        }
                    }

                    if (discovered.isEmpty()) {
                        Text(
                            if (discovering) "Looking for AirMouse Receiver…"
                            else "No PCs found yet. Enter your PC's Wi-Fi IP below.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        LazyColumn(
                            modifier = Modifier.heightIn(max = 150.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(discovered, key = { it.serverId }) { pc: DiscoveredHost ->
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            selectedIp = pc.ip
                                            selectedName = pc.name
                                            selectedPort = pc.tcpPort
                                            pairingCode = ""
                                            client.clearPairingError()
                                        }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Outlined.DesktopWindows, null, modifier = Modifier.size(20.dp))
                                        Spacer(Modifier.width(10.dp))
                                        Column {
                                            Text(pc.name, fontWeight = FontWeight.SemiBold)
                                            Text(pc.ip, style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    HorizontalDivider()
                    OutlinedTextField(
                        value = manualIp,
                        onValueChange = { manualIp = it },
                        label = { Text("Manual PC IP address") },
                        placeholder = { Text("192.168.1.10") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        onClick = {
                            selectedIp = manualIp.trim()
                            selectedName = manualIp.trim()
                            selectedPort = ProtocolConstants.TCP_PORT
                            pairingCode = ""
                            client.clearPairingError()
                        },
                        enabled = manualIp.isNotBlank(),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Pair with IP") }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Enter the 6-digit pairing code shown in AirMouse Receiver on ${selectedName ?: selectedIp}.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = pairingCode,
                        onValueChange = { pairingCode = it.filter { c -> c.isDigit() }.take(6) },
                        label = { Text("6-digit code") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (pairError != null) {
                        Text(
                            pairError!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    if (isPairing) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        },
        confirmButton = {
            if (selectedIp != null) {
                Button(
                    enabled = pairingCode.length == 6 && !isPairing,
                    onClick = {
                        client.pairAndConnect(
                            hostIp = selectedIp!!,
                            tcpPort = selectedPort,
                            pairingCode = pairingCode,
                            onSuccess = onDismiss
                        )
                    }
                ) { Text("Pair") }
            }
        },
        dismissButton = {
            TextButton(onClick = {
                if (selectedIp != null) selectedIp = null else onDismiss()
            }) { Text(if (selectedIp != null) "Back" else "Close") }
        }
    )
}

@Composable
fun SettingsDialog(
    settings: AppSettings,
    onUpdate: (AppSettings) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentVersion = remember { UpdateChecker.getCurrentVersionName(context) }
    var iconChangedNotice by remember { mutableStateOf(false) }
    var updateStatus by remember { mutableStateOf<UpdateStatus>(UpdateStatus.Idle) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Outlined.Palette, contentDescription = null)
                Text("Customize & Settings")
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Appearance section
                Text("Appearance", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("system" to "Auto", "light" to "Light", "dark" to "Dark").forEach { (id, label) ->
                        FilterChip(
                            selected = settings.themeMode == id,
                            onClick = { onUpdate(settings.copy(themeMode = id)) },
                            label = { Text(label) }
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Pure black (AMOLED)", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "True #000000 surfaces in dark mode",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = settings.amoledDark,
                        onCheckedChange = { onUpdate(settings.copy(amoledDark = it)) }
                    )
                }

                // Color theme swatches
                Text("Color palette", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    ColorPresets.forEach { preset ->
                        val selected = settings.colorPreset == preset.id
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { onUpdate(settings.copy(colorPreset = preset.id)) }
                                .padding(4.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(preset.swatch)
                                    .border(
                                        width = if (selected) 3.dp else 1.dp,
                                        color = if (selected) MaterialTheme.colorScheme.onSurface
                                        else Color.Transparent,
                                        shape = CircleShape
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                if (selected) {
                                    Icon(
                                        Icons.Outlined.Check,
                                        contentDescription = "Selected",
                                        tint = Color.White,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                preset.label,
                                fontSize = 11.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
                }

                // App Icon picker
                Text("App icon", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AppIconOptions.forEach { option ->
                        val selected = settings.appIcon == option.id
                        AppIconPreviewChip(
                            option = option,
                            selected = selected,
                            onClick = {
                                if (!selected) {
                                    onUpdate(settings.copy(appIcon = option.id))
                                    applyAppIcon(context, option.id)
                                    iconChangedNotice = true
                                }
                            }
                        )
                    }
                }
                if (iconChangedNotice) {
                    Text(
                        "Icon updated — it may take a moment to refresh on your home screen.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }

                HorizontalDivider()

                // Pointer & input settings
                Text("Pointer & Input", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                Column {
                    Text("Trackpad sensitivity (${"%.1f".format(settings.trackpadSensitivity)}×)", style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = settings.trackpadSensitivity,
                        onValueChange = { onUpdate(settings.copy(trackpadSensitivity = it)) },
                        valueRange = 0.5f..3.5f
                    )
                }
                Column {
                    Text("Air mouse sensitivity (${"%.1f".format(settings.airMouseSensitivity)}×)", style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = settings.airMouseSensitivity,
                        onValueChange = { onUpdate(settings.copy(airMouseSensitivity = it)) },
                        valueRange = 0.5f..3.5f
                    )
                }
                Column {
                    Text("Air mouse smoothing (${(settings.airMouseSmoothing * 100).toInt()}%)", style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = settings.airMouseSmoothing,
                        onValueChange = { onUpdate(settings.copy(airMouseSmoothing = it)) },
                        valueRange = 0f..0.85f
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Invert scroll")
                    Switch(
                        checked = settings.invertScroll,
                        onCheckedChange = { onUpdate(settings.copy(invertScroll = it)) }
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Haptic feedback")
                    Switch(
                        checked = settings.hapticFeedback,
                        onCheckedChange = { onUpdate(settings.copy(hapticFeedback = it)) }
                    )
                }

                HorizontalDivider()

                // In-app updates section
                Text("Updates", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("AirMouse v$currentVersion", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        val statusLabel = when (val s = updateStatus) {
                            UpdateStatus.Idle -> "Check GitHub for newer releases"
                            UpdateStatus.Checking -> "Checking for updates…"
                            UpdateStatus.UpToDate -> "You're up to date!"
                            UpdateStatus.NoReleasesYet -> "No releases published yet"
                            is UpdateStatus.UpdateAvailable -> "New version ${s.update.versionTag} available"
                            is UpdateStatus.Downloading -> "Downloading… ${(s.progress * 100).toInt()}%"
                            is UpdateStatus.Error -> s.message
                        }
                        Text(
                            statusLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = when (updateStatus) {
                                UpdateStatus.UpToDate, is UpdateStatus.UpdateAvailable -> MaterialTheme.colorScheme.tertiary
                                is UpdateStatus.Error -> MaterialTheme.colorScheme.error
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                    when (val s = updateStatus) {
                        is UpdateStatus.UpdateAvailable -> {
                            Button(
                                onClick = {
                                    scope.launch {
                                        updateStatus = UpdateStatus.Downloading(0f)
                                        updateStatus = UpdateChecker.downloadAndInstall(context, s.update) { p ->
                                            updateStatus = UpdateStatus.Downloading(p)
                                        }
                                    }
                                }
                            ) { Text(if (s.update.apkUrl != null) "Update" else "Open") }
                        }
                        else -> {
                            FilledTonalButton(
                                enabled = updateStatus !is UpdateStatus.Checking && updateStatus !is UpdateStatus.Downloading,
                                onClick = {
                                    scope.launch {
                                        updateStatus = UpdateStatus.Checking
                                        updateStatus = UpdateChecker.checkForUpdate(currentVersion)
                                    }
                                }
                            ) { Text("Check") }
                        }
                    }
                }
                if (updateStatus is UpdateStatus.Downloading) {
                    LinearProgressIndicator(
                        progress = { (updateStatus as UpdateStatus.Downloading).progress },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                val availNotes = (updateStatus as? UpdateStatus.UpdateAvailable)?.update?.notes
                if (!availNotes.isNullOrBlank()) {
                    Text(
                        availNotes,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text("Done") }
        }
    )
}

@Composable
private fun AppIconPreviewChip(
    option: AppIconOption,
    selected: Boolean,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(4.dp)
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(15.dp))
                .border(
                    width = if (selected) 2.5.dp else 1.dp,
                    color = if (selected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outlineVariant,
                    shape = RoundedCornerShape(15.dp)
                )
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawRect(color = option.bgColor)
                val cx = size.width / 2f
                val cy = size.height / 2f
                rotate(degrees = 40f, pivot = Offset(cx, cy)) {
                    // Mouse body
                    val bodyW = size.width * 0.34f
                    val bodyH = size.height * 0.44f
                    drawRoundRect(
                        color = option.mouseColor,
                        topLeft = Offset(cx - bodyW / 2f, cy - bodyH * 0.32f),
                        size = Size(bodyW, bodyH),
                        cornerRadius = CornerRadius(bodyW / 2f, bodyW / 2f)
                    )
                    // Scroll wheel cutout
                    val wheelW = bodyW * 0.22f
                    val wheelH = bodyH * 0.24f
                    drawRoundRect(
                        color = option.bgColor,
                        topLeft = Offset(cx - wheelW / 2f, cy - bodyH * 0.16f),
                        size = Size(wheelW, wheelH),
                        cornerRadius = CornerRadius(wheelW / 2f, wheelW / 2f)
                    )
                    // Two signal arcs
                    val strokeW = size.width * 0.065f
                    val r1 = size.width * 0.15f
                    drawArc(
                        color = option.waveColor,
                        startAngle = -135f,
                        sweepAngle = 90f,
                        useCenter = false,
                        topLeft = Offset(cx - r1, cy - r1 - size.height * 0.06f),
                        size = Size(r1 * 2f, r1 * 2f),
                        style = Stroke(width = strokeW, cap = StrokeCap.Round)
                    )
                    val r2 = size.width * 0.26f
                    drawArc(
                        color = option.waveColor,
                        startAngle = -135f,
                        sweepAngle = 90f,
                        useCenter = false,
                        topLeft = Offset(cx - r2, cy - r2 - size.height * 0.06f),
                        size = Size(r2 * 2f, r2 * 2f),
                        style = Stroke(width = strokeW, cap = StrokeCap.Round)
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            option.label,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
        )
    }
}
