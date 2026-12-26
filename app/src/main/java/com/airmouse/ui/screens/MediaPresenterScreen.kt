package com.airmouse.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.airmouse.net.AirMouseClient
import com.airmouse.ui.components.RepeatHoldSurface
import com.airmouse.ui.theme.LocalIsNothingTheme
import kotlinx.coroutines.delay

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
    val isNothing = LocalIsNothingTheme.current
    var mode by remember { mutableIntStateOf(0) } // 0 = Media, 1 = Presenter, 2 = Capture
    var isPlaying by remember { mutableStateOf(false) }
    var playPulse by remember { mutableStateOf(false) }

    val captureStatus by client.captureStatus.collectAsState()
    val isRecording by client.isRecording.collectAsState()
    val isRecordingPaused by client.isRecordingPaused.collectAsState()
    val pcVolume by client.pcVolume.collectAsState()
    val pcMuted by client.pcMuted.collectAsState()

    LaunchedEffect(mode) {
        if (mode == 0) client.requestVolume()
    }

    val playScale by animateFloatAsState(
        targetValue = if (playPulse) 0.90f else 1f,
        animationSpec = spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMedium),
        label = "playScale"
    )

    LaunchedEffect(playPulse) {
        if (playPulse) {
            delay(130L)
            playPulse = false
        }
    }

    fun cmd(name: String) {
        if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        client.command(name)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            SegmentedButton(
                selected = mode == 0,
                onClick = { mode = 0 },
                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 3),
                icon = { Icon(Icons.Outlined.PlayCircle, null, modifier = Modifier.size(16.dp)) }
            ) { Text("Media", maxLines = 1) }
            SegmentedButton(
                selected = mode == 1,
                onClick = { mode = 1 },
                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 3),
                icon = { Icon(Icons.Outlined.Slideshow, null, modifier = Modifier.size(16.dp)) }
            ) { Text("Present", maxLines = 1) }
            SegmentedButton(
                selected = mode == 2,
                onClick = { mode = 2 },
                shape = SegmentedButtonDefaults.itemShape(index = 2, count = 3),
                icon = { Icon(Icons.Outlined.Videocam, null, modifier = Modifier.size(16.dp)) }
            ) { Text("Capture", maxLines = 1) }
        }

        BoxWithConstraints(modifier = Modifier.fillMaxWidth().weight(1f)) {
            val isWide = maxWidth > maxHeight

            when (mode) {
                0 -> {
                    val transportRow: @Composable () -> Unit = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(20.dp)
                        ) {
                            FilledTonalIconButton(
                                onClick = { cmd("prev_track") },
                                modifier = Modifier.size(66.dp),
                                shape = CircleShape
                            ) {
                                Icon(Icons.Outlined.SkipPrevious, "Previous track", modifier = Modifier.size(34.dp))
                            }

                            FilledIconButton(
                                onClick = {
                                    playPulse = true
                                    isPlaying = !isPlaying
                                    cmd("play_pause")
                                },
                                modifier = Modifier
                                    .size(96.dp)
                                    .scale(playScale),
                                shape = CircleShape
                            ) {
                                AnimatedContent(
                                    targetState = isPlaying,
                                    transitionSpec = {
                                        (fadeIn() + scaleIn(initialScale = 0.65f))
                                            .togetherWith(fadeOut() + scaleOut(targetScale = 0.65f))
                                    },
                                    label = "playPauseIcon"
                                ) { playing ->
                                    Icon(
                                        imageVector = if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                                        contentDescription = if (playing) "Pause" else "Play",
                                        modifier = Modifier.size(48.dp)
                                    )
                                }
                            }

                            FilledTonalIconButton(
                                onClick = { cmd("next_track") },
                                modifier = Modifier.size(66.dp),
                                shape = CircleShape
                            ) {
                                Icon(Icons.Outlined.SkipNext, "Next track", modifier = Modifier.size(34.dp))
                            }
                        }
                    }

                    val volumeAndSeekColumn: @Composable (Modifier) -> Unit = { mod ->
                        Column(
                            modifier = mod,
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(if (isNothing) 14.dp else 24.dp),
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
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp)
                                        .padding(bottom = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Slider(
                                        value = pcVolume.toFloat(),
                                        onValueChange = { client.setVolume(it.toInt()) },
                                        valueRange = 0f..100f,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        if (pcMuted) "Muted" else "${pcVolume}%",
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1
                                    )
                                }
                            }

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
                                    shape = RoundedCornerShape(27.dp),
                                    initialDelayMs = 300L,
                                    repeatIntervalMs = 95L
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center,
                                        modifier = Modifier.padding(horizontal = 8.dp)
                                    ) {
                                        Icon(Icons.Outlined.FastRewind, null, modifier = Modifier.size(20.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Back", maxLines = 1, softWrap = false)
                                    }
                                }

                                OutlinedButton(
                                    onClick = {
                                        isPlaying = false
                                        cmd("stop")
                                    },
                                    modifier = Modifier.weight(1f).height(54.dp),
                                    shape = RoundedCornerShape(27.dp),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                                ) {
                                    Icon(Icons.Outlined.Stop, null, modifier = Modifier.size(20.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Stop", maxLines = 1, softWrap = false)
                                }

                                RepeatHoldSurface(
                                    onStep = {
                                        if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        client.keyTap(keyName = "right")
                                    },
                                    modifier = Modifier.weight(1f).height(54.dp),
                                    shape = RoundedCornerShape(27.dp),
                                    initialDelayMs = 300L,
                                    repeatIntervalMs = 95L
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center,
                                        modifier = Modifier.padding(horizontal = 8.dp)
                                    ) {
                                        Text("Seek", maxLines = 1, softWrap = false)
                                        Spacer(Modifier.width(4.dp))
                                        Icon(Icons.Outlined.FastForward, null, modifier = Modifier.size(20.dp))
                                    }
                                }
                            }
                        }
                    }

                    if (isWide) {
                        Row(
                            modifier = Modifier.fillMaxSize(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(24.dp)
                        ) {
                            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                transportRow()
                            }
                            volumeAndSeekColumn(Modifier.weight(1.1f))
                        }
                    } else {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(26.dp, Alignment.CenterVertically)
                        ) {
                            transportRow()
                            volumeAndSeekColumn(Modifier.fillMaxWidth())
                        }
                    }
                }

                1 -> {
                    // Presenter mode
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = airMouseActive,
                                enabled = gyroAvailable,
                                onClick = onToggleAirMouse,
                                label = { Text("Laser / Air Mouse", maxLines = 1) },
                                leadingIcon = { Icon(Icons.Outlined.Sensors, null, modifier = Modifier.size(18.dp)) }
                            )
                            if (airMouseActive) {
                                AssistChip(
                                    onClick = onRecenterAirMouse,
                                    label = { Text("Recenter", maxLines = 1) }
                                )
                            }
                        }

                        if (isWide) {
                            Row(
                                modifier = Modifier.fillMaxWidth().weight(1f),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                FilledTonalButton(
                                    onClick = { cmd("prev_slide") },
                                    modifier = Modifier.weight(0.85f).fillMaxHeight(),
                                    shape = RoundedCornerShape(if (isNothing) 16.dp else 28.dp)
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(Icons.AutoMirrored.Outlined.NavigateBefore, null, modifier = Modifier.size(40.dp))
                                        Text("Previous", style = MaterialTheme.typography.titleMedium, maxLines = 1)
                                    }
                                }
                                Button(
                                    onClick = { cmd("next_slide") },
                                    modifier = Modifier.weight(1.35f).fillMaxHeight(),
                                    shape = RoundedCornerShape(if (isNothing) 18.dp else 32.dp)
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(Icons.AutoMirrored.Outlined.NavigateNext, null, modifier = Modifier.size(52.dp))
                                        Text("Next slide", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                    }
                                }
                            }
                        } else {
                            Button(
                                onClick = { cmd("next_slide") },
                                modifier = Modifier.fillMaxWidth().weight(1.3f),
                                shape = RoundedCornerShape(if (isNothing) 18.dp else 32.dp)
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(Icons.AutoMirrored.Outlined.NavigateNext, null, modifier = Modifier.size(56.dp))
                                    Text("Next slide", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                }
                            }
                            FilledTonalButton(
                                onClick = { cmd("prev_slide") },
                                modifier = Modifier.fillMaxWidth().weight(0.7f),
                                shape = RoundedCornerShape(if (isNothing) 16.dp else 28.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Outlined.NavigateBefore, null, modifier = Modifier.size(36.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Previous slide", style = MaterialTheme.typography.titleMedium, maxLines = 1)
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(onClick = { cmd("start_show") }, modifier = Modifier.weight(1f).height(46.dp), shape = RoundedCornerShape(16.dp)) { Text("Start", maxLines = 1) }
                            OutlinedButton(onClick = { cmd("end_show") }, modifier = Modifier.weight(1f).height(46.dp), shape = RoundedCornerShape(16.dp)) { Text("End", maxLines = 1) }
                            OutlinedButton(onClick = { cmd("black_screen") }, modifier = Modifier.weight(1f).height(46.dp), shape = RoundedCornerShape(16.dp)) { Text("Black", maxLines = 1) }
                            OutlinedButton(onClick = { cmd("white_screen") }, modifier = Modifier.weight(1f).height(46.dp), shape = RoundedCornerShape(16.dp)) { Text("White", maxLines = 1) }
                        }
                    }
                }

                else -> {
                    // Capture mode: Screenshot + Snipping Tool + Screen Record (Start/Stop, Pause/Resume, Mic Mute)
                    val cardShape = RoundedCornerShape(if (isNothing) 14.dp else 24.dp)
                    val screenshotCard: @Composable (Modifier) -> Unit = { mod ->
                        Card(
                            modifier = mod,
                            shape = cardShape,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text("Screenshots", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Button(
                                        onClick = { cmd("screenshot_full") },
                                        modifier = Modifier.weight(1f).height(56.dp),
                                        shape = RoundedCornerShape(if (isNothing) 10.dp else 18.dp)
                                    ) {
                                        Icon(Icons.Outlined.ScreenshotMonitor, null, modifier = Modifier.size(20.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Full Screen", maxLines = 1)
                                    }
                                    FilledTonalButton(
                                        onClick = { cmd("screenshot_snip") },
                                        modifier = Modifier.weight(1f).height(56.dp),
                                        shape = RoundedCornerShape(if (isNothing) 10.dp else 18.dp)
                                    ) {
                                        Icon(Icons.Outlined.ContentCut, null, modifier = Modifier.size(20.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Snip Tool", maxLines = 1)
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { cmd("screenshot_to_phone") },
                                        modifier = Modifier.weight(1.1f).height(42.dp),
                                        shape = RoundedCornerShape(if (isNothing) 10.dp else 14.dp)
                                    ) {
                                        Icon(Icons.Outlined.PhonelinkSetup, null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Save to Phone", maxLines = 1)
                                    }
                                    OutlinedButton(
                                        onClick = { cmd("open_screenshots") },
                                        modifier = Modifier.weight(1f).height(42.dp),
                                        shape = RoundedCornerShape(if (isNothing) 10.dp else 14.dp)
                                    ) {
                                        Icon(Icons.Outlined.FolderOpen, null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("PC Folder", maxLines = 1)
                                    }
                                }
                            }
                        }
                    }

                    val recordCard: @Composable (Modifier) -> Unit = { mod ->
                        Card(
                            modifier = mod,
                            shape = cardShape,
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("Screen Record", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                                    if (isRecording) {
                                        Text(
                                            if (isRecordingPaused) "PAUSED" else "● REC",
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = if (isRecordingPaused) MaterialTheme.colorScheme.tertiary else Color(0xFFD71921)
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Button(
                                        onClick = { cmd("record_toggle") },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = if (isRecording) Color(0xFFD71921) else MaterialTheme.colorScheme.primary,
                                            contentColor = Color.White
                                        ),
                                        modifier = Modifier.weight(1.2f).height(58.dp),
                                        shape = RoundedCornerShape(if (isNothing) 10.dp else 18.dp)
                                    ) {
                                        Icon(
                                            if (isRecording) Icons.Outlined.StopCircle else Icons.Outlined.FiberManualRecord,
                                            null,
                                            modifier = Modifier.size(22.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(if (isRecording) "Stop Rec" else "Record", maxLines = 1)
                                    }

                                    FilledTonalButton(
                                        onClick = { cmd("record_pause") },
                                        modifier = Modifier.weight(1f).height(58.dp),
                                        shape = RoundedCornerShape(if (isNothing) 10.dp else 18.dp)
                                    ) {
                                        Icon(
                                            if (isRecordingPaused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                                            null,
                                            modifier = Modifier.size(20.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(if (isRecordingPaused) "Resume" else "Pause", maxLines = 1)
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { cmd("record_mic") },
                                        modifier = Modifier.weight(1f).height(42.dp),
                                        shape = RoundedCornerShape(if (isNothing) 10.dp else 14.dp)
                                    ) {
                                        Icon(Icons.Outlined.Mic, null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Mic Mute", maxLines = 1)
                                    }
                                    OutlinedButton(
                                        onClick = { cmd("open_captures") },
                                        modifier = Modifier.weight(1f).height(42.dp),
                                        shape = RoundedCornerShape(if (isNothing) 10.dp else 14.dp)
                                    ) {
                                        Icon(Icons.Outlined.VideoLibrary, null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Captures", maxLines = 1)
                                    }
                                }
                                Text(
                                    "Record uses Windows Game Bar (Win+Alt+R). Pause sends Ctrl+Shift+P (OBS / ShareX).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)
                    ) {
                        if (isWide) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                screenshotCard(Modifier.weight(1f))
                                recordCard(Modifier.weight(1.1f))
                            }
                        } else {
                            screenshotCard(Modifier.fillMaxWidth())
                            recordCard(Modifier.fillMaxWidth())
                        }

                        if (!captureStatus.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.align(Alignment.CenterHorizontally)
                            ) {
                                Text(
                                    captureStatus.orEmpty(),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
