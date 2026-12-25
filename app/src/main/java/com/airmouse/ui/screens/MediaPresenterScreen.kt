package com.airmouse.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.NavigateBefore
import androidx.compose.material.icons.automirrored.outlined.NavigateNext
import androidx.compose.material.icons.automirrored.outlined.VolumeDown
import androidx.compose.material.icons.automirrored.outlined.VolumeOff
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.airmouse.net.AirMouseClient
import com.airmouse.ui.components.RepeatHoldSurface

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaPresenterScreen(
    client: AirMouseClient,
    hapticsEnabled: Boolean,
    airMouseActive: Boolean,
    gyroAvailable: Boolean,
    onToggleAirMouse: () -> Unit,
    onRecenterAirMouse: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    var mode by remember { mutableIntStateOf(0) } // 0 = Media, 1 = Presenter

    fun cmd(name: String) {
        if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        client.command(name)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            SegmentedButton(
                selected = mode == 0,
                onClick = { mode = 0 },
                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                icon = { Icon(Icons.Outlined.PlayCircle, null, modifier = Modifier.size(18.dp)) }
            ) { Text("Media Remote") }
            SegmentedButton(
                selected = mode == 1,
                onClick = { mode = 1 },
                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                icon = { Icon(Icons.Outlined.Slideshow, null, modifier = Modifier.size(18.dp)) }
            ) { Text("Presenter") }
        }

        if (mode == 0) {
            // Media remote
            Spacer(Modifier.weight(0.5f))

            // Primary transport controls
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(20.dp)
            ) {
                FilledTonalIconButton(
                    onClick = { cmd("prev_track") },
                    modifier = Modifier.size(68.dp),
                    shape = CircleShape
                ) {
                    Icon(Icons.Outlined.SkipPrevious, "Previous track", modifier = Modifier.size(34.dp))
                }

                FilledIconButton(
                    onClick = { cmd("play_pause") },
                    modifier = Modifier.size(96.dp),
                    shape = CircleShape
                ) {
                    Icon(Icons.Outlined.PlayArrow, "Play or pause", modifier = Modifier.size(48.dp))
                }

                FilledTonalIconButton(
                    onClick = { cmd("next_track") },
                    modifier = Modifier.size(68.dp),
                    shape = CircleShape
                ) {
                    Icon(Icons.Outlined.SkipNext, "Next track", modifier = Modifier.size(34.dp))
                }
            }

            // Volume bar
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RepeatHoldSurface(
                        onStep = { cmd("vol_down") },
                        modifier = Modifier.size(64.dp),
                        shape = CircleShape,
                        repeatIntervalMs = 80L
                    ) { Icon(Icons.AutoMirrored.Outlined.VolumeDown, "Volume down", modifier = Modifier.size(28.dp)) }

                    OutlinedIconButton(
                        onClick = { cmd("mute") },
                        modifier = Modifier.size(60.dp)
                    ) { Icon(Icons.AutoMirrored.Outlined.VolumeOff, "Mute", modifier = Modifier.size(26.dp)) }

                    RepeatHoldSurface(
                        onStep = { cmd("vol_up") },
                        modifier = Modifier.size(64.dp),
                        shape = CircleShape,
                        repeatIntervalMs = 80L
                    ) { Icon(Icons.AutoMirrored.Outlined.VolumeUp, "Volume up", modifier = Modifier.size(28.dp)) }
                }
            }

            // Seek / Stop row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                RepeatHoldSurface(
                    onStep = {
                        if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        client.keyTap(keyName = "left")
                    },
                    modifier = Modifier.weight(1f).height(54.dp),
                    shape = RoundedCornerShape(18.dp),
                    initialDelayMs = 300L,
                    repeatIntervalMs = 95L
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Outlined.FastRewind, null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Back")
                    }
                }
                OutlinedButton(
                    onClick = { cmd("stop") },
                    modifier = Modifier.weight(0.9f).height(54.dp),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Icon(Icons.Outlined.Stop, null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Stop")
                }
                RepeatHoldSurface(
                    onStep = {
                        if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        client.keyTap(keyName = "right")
                    },
                    modifier = Modifier.weight(1f).height(54.dp),
                    shape = RoundedCornerShape(18.dp),
                    initialDelayMs = 300L,
                    repeatIntervalMs = 95L
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Seek")
                        Spacer(Modifier.width(6.dp))
                        Icon(Icons.Outlined.FastForward, null, modifier = Modifier.size(20.dp))
                    }
                }
            }

            Spacer(Modifier.weight(1f))
        } else {
            // Presenter mode
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = airMouseActive,
                    enabled = gyroAvailable,
                    onClick = onToggleAirMouse,
                    label = { Text("Laser / Air Mouse") },
                    leadingIcon = { Icon(Icons.Outlined.Sensors, null, modifier = Modifier.size(18.dp)) }
                )
                if (airMouseActive) {
                    AssistChip(
                        onClick = onRecenterAirMouse,
                        label = { Text("Recenter") }
                    )
                }
            }

            // Huge Next slide button
            Button(
                onClick = { cmd("next_slide") },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1.3f),
                shape = RoundedCornerShape(32.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.AutoMirrored.Outlined.NavigateNext, null, modifier = Modifier.size(56.dp))
                    Text("Next slide", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                }
            }

            // Previous slide button
            FilledTonalButton(
                onClick = { cmd("prev_slide") },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(0.75f),
                shape = RoundedCornerShape(28.dp)
            ) {
                Icon(Icons.AutoMirrored.Outlined.NavigateBefore, null, modifier = Modifier.size(36.dp))
                Spacer(Modifier.width(6.dp))
                Text("Previous slide", style = MaterialTheme.typography.titleMedium)
            }

            // Slideshow controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { cmd("start_show") },
                    modifier = Modifier.weight(1f).height(50.dp),
                    shape = RoundedCornerShape(16.dp)
                ) { Text("Start (F5)") }
                OutlinedButton(
                    onClick = { cmd("end_show") },
                    modifier = Modifier.weight(1f).height(50.dp),
                    shape = RoundedCornerShape(16.dp)
                ) { Text("End (Esc)") }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { cmd("black_screen") },
                    modifier = Modifier.weight(1f).height(50.dp),
                    shape = RoundedCornerShape(16.dp)
                ) { Text("Black screen") }
                OutlinedButton(
                    onClick = { cmd("white_screen") },
                    modifier = Modifier.weight(1f).height(50.dp),
                    shape = RoundedCornerShape(16.dp)
                ) { Text("White screen") }
            }
        }
    }
}
