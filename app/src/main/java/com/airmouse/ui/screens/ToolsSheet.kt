package com.airmouse.ui.screens

import android.content.ClipboardManager
import android.content.Context
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.airmouse.net.AirMouseClient
import com.airmouse.net.ConnectionState
import com.airmouse.ui.theme.LocalIsNothingTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolsSheet(
    client: AirMouseClient,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val isNothing = LocalIsNothingTheme.current
    val connState by client.connectionState.collectAsState()
    val transferStatus by client.transferStatus.collectAsState()
    val peekFrameB64 by client.peekFrameBase64.collectAsState()
    val isConnected = connState is ConnectionState.Connected

    var peekActive by remember { mutableStateOf(false) }
    var confirmPower by remember { mutableStateOf<Pair<String, String>?>(null) }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) client.sendFileToPc(uri)
    }

    LaunchedEffect(peekActive, isConnected) {
        if (peekActive && isConnected) client.startScreenPeek()
        else client.stopScreenPeek()
    }

    DisposableEffect(Unit) {
        onDispose { client.stopScreenPeek() }
    }

    val cardShape = RoundedCornerShape(if (isNothing) 12.dp else 20.dp)
    val btnShape = RoundedCornerShape(if (isNothing) 8.dp else 14.dp)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 600.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                if (isNothing) "PC HUB" else "PC Hub & Tools",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )

            if (!transferStatus.isNullOrBlank()) {
                Surface(
                    shape = btnShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        transferStatus.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }

            // 1. Two-Way Clipboard & Files
            Card(
                shape = cardShape,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Clipboard & Files", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            enabled = isConnected,
                            onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                val text = cm.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                                if (text.isNotEmpty()) client.sendClipboardToPc(text)
                            },
                            modifier = Modifier.weight(1f),
                            shape = btnShape
                        ) {
                            Icon(Icons.Outlined.Upload, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Send Clip", maxLines = 1)
                        }
                        FilledTonalButton(
                            enabled = isConnected,
                            onClick = { client.requestClipboardFromPc() },
                            modifier = Modifier.weight(1f),
                            shape = btnShape
                        ) {
                            Icon(Icons.Outlined.Download, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Pull Clip", maxLines = 1)
                        }
                    }
                    Button(
                        enabled = isConnected,
                        onClick = { filePicker.launch(arrayOf("*/*")) },
                        modifier = Modifier.fillMaxWidth(),
                        shape = btnShape
                    ) {
                        Icon(Icons.Outlined.AttachFile, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Send File to PC", maxLines = 1)
                    }
                }
            }

            // 2. Screen Peek (Live PC Preview)
            Card(
                shape = cardShape,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Screen Peek (Live View)", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                        Switch(
                            checked = peekActive,
                            enabled = isConnected,
                            onCheckedChange = { peekActive = it }
                        )
                    }
                    if (peekActive) {
                        val bmp = remember(peekFrameB64) {
                            peekFrameB64?.let {
                                runCatching {
                                    val bytes = Base64.decode(it, Base64.DEFAULT)
                                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                                }.getOrNull()
                            }
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(16f / 9f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerLowest),
                            contentAlignment = Alignment.Center
                        ) {
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp,
                                    contentDescription = "PC Screen Peek",
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Text("Waiting for PC screen frame…", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }

            // 3. Power Controls
            Card(
                shape = cardShape,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Power Controls", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            enabled = isConnected,
                            onClick = { client.command("power_lock") },
                            modifier = Modifier.weight(1f),
                            shape = btnShape
                        ) { Text("Lock", maxLines = 1) }
                        OutlinedButton(
                            enabled = isConnected,
                            onClick = { client.command("power_display_off") },
                            modifier = Modifier.weight(1f),
                            shape = btnShape
                        ) { Text("Screen Off", maxLines = 1) }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            enabled = isConnected,
                            onClick = { confirmPower = "power_sleep" to "Sleep PC" },
                            modifier = Modifier.weight(1f),
                            shape = btnShape
                        ) { Text("Sleep", maxLines = 1) }
                        FilledTonalButton(
                            enabled = isConnected,
                            onClick = { confirmPower = "power_restart" to "Restart PC" },
                            modifier = Modifier.weight(1f),
                            shape = btnShape
                        ) { Text("Restart", maxLines = 1) }
                        FilledTonalButton(
                            enabled = isConnected,
                            onClick = { confirmPower = "power_shutdown" to "Shut Down PC" },
                            modifier = Modifier.weight(1f),
                            shape = btnShape,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.errorContainer,
                                contentColor = MaterialTheme.colorScheme.onErrorContainer
                            )
                        ) { Text("Off", maxLines = 1) }
                    }
                }
            }
        }
    }

    val pending = confirmPower
    if (pending != null) {
        AlertDialog(
            onDismissRequest = { confirmPower = null },
            title = { Text("${pending.second}?") },
            text = { Text("Are you sure you want to ${pending.second.lowercase()}?") },
            confirmButton = {
                Button(onClick = {
                    client.command(pending.first)
                    confirmPower = null
                }) { Text("Confirm") }
            },
            dismissButton = {
                TextButton(onClick = { confirmPower = null }) { Text("Cancel") }
            }
        )
    }
}
