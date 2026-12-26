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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.airmouse.net.AirMouseClient
import com.airmouse.ui.components.RepeatHoldSurface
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
    var mode by remember { mutableIntStateOf(0) } // 0 = Media, 1 = Presenter
    var isPlaying by remember { mutableStateOf(false) }
    var playPulse by remember { mutableStateOf(false) }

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
                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                icon = { Icon(Icons.Outlined.PlayCircle, null, modifier = Modifier.size(18.dp)) }
            ) { Text("Media Remote", maxLines = 1) }
            SegmentedButton(
                selected = mode == 1,
                onClick = { mode = 1 },
                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                icon = { Icon(Icons.Outlined.Slideshow, null, modifier = Modifier.size(18.dp)) }
            ) { Text("Presenter", maxLines = 1) }
        }

        BoxWithConstraints(modifier = Modifier.fillMaxWidth().weight(1f)) {
            val isWide = maxWidth > maxHeight

            if (mode == 0) {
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

                        // Fixed single-line Back / Stop / Seek buttons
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
            } else {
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
                                shape = RoundedCornerShape(28.dp)
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Icon(Icons.AutoMirrored.Outlined.NavigateBefore, null, modifier = Modifier.size(40.dp))
                                    Text("Previous", style = MaterialTheme.typography.titleMedium, maxLines = 1)
                                }
                            }
                            Button(
                                onClick = { cmd("next_slide") },
                                modifier = Modifier.weight(1.35f).fillMaxHeight(),
                                shape = RoundedCornerShape(32.dp)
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
                            shape = RoundedCornerShape(32.dp)
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.AutoMirrored.Outlined.NavigateNext, null, modifier = Modifier.size(56.dp))
                                Text("Next slide", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            }
                        }
                        FilledTonalButton(
                            onClick = { cmd("prev_slide") },
                            modifier = Modifier.fillMaxWidth().weight(0.7f),
                            shape = RoundedCornerShape(28.dp)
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
                        OutlinedButton(onClick = { cmd("start_show") }, modifier = Modifier.weight(1f).height(46.dp), shape = RoundedCornerShape(16.dp)) { Text("Start (F5)", maxLines = 1) }
                        OutlinedButton(onClick = { cmd("end_show") }, modifier = Modifier.weight(1f).height(46.dp), shape = RoundedCornerShape(16.dp)) { Text("End (Esc)", maxLines = 1) }
                        OutlinedButton(onClick = { cmd("black_screen") }, modifier = Modifier.weight(1f).height(46.dp), shape = RoundedCornerShape(16.dp)) { Text("Black", maxLines = 1) }
                        OutlinedButton(onClick = { cmd("white_screen") }, modifier = Modifier.weight(1f).height(46.dp), shape = RoundedCornerShape(16.dp)) { Text("White", maxLines = 1) }
                    }
                }
            }
        }
    }
}
