package com.airmouse.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.airmouse.data.AppSettings
import com.airmouse.input.WinVk
import com.airmouse.net.AirMouseClient
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.hypot

@Composable
fun TrackpadScreen(
    client: AirMouseClient,
    settings: AppSettings,
    airMouseActive: Boolean,
    gyroAvailable: Boolean,
    onToggleAirMouse: () -> Unit,
    onRecenterAirMouse: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    var dragLocked by remember { mutableStateOf(false) }
    var lastGestureHint by remember { mutableStateOf<String?>(null) }

    fun pulse() {
        if (settings.hapticFeedback) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    fun showHint(label: String) {
        lastGestureHint = label
    }

    LaunchedEffect(lastGestureHint) {
        if (lastGestureHint != null) {
            delay(1300L)
            lastGestureHint = null
        }
    }

    // Release drag lock if leaving this screen
    DisposableEffect(Unit) {
        onDispose {
            if (dragLocked) client.mouseButton("left", "up")
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Air mouse + quick toolbar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = airMouseActive,
                enabled = gyroAvailable,
                onClick = { pulse(); onToggleAirMouse() },
                label = { Text(if (gyroAvailable) "Air Mouse" else "No Gyro") },
                leadingIcon = {
                    Icon(
                        if (airMouseActive) Icons.Outlined.Sensors else Icons.Outlined.ScreenRotation,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
            )
            if (airMouseActive) {
                AssistChip(
                    onClick = { pulse(); onRecenterAirMouse() },
                    label = { Text("Recenter") },
                    leadingIcon = {
                        Icon(Icons.Outlined.CenterFocusStrong, null, modifier = Modifier.size(18.dp))
                    }
                )
            }
            FilterChip(
                selected = dragLocked,
                onClick = {
                    pulse()
                    dragLocked = !dragLocked
                    client.mouseButton("left", if (dragLocked) "down" else "up")
                },
                label = { Text("Drag") },
                leadingIcon = {
                    Icon(Icons.Outlined.PanTool, null, modifier = Modifier.size(18.dp))
                }
            )
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onOpenSettings) {
                Icon(Icons.Outlined.Tune, contentDescription = "Settings")
            }
        }

        // Main laptop-style Precision Touchpad surface
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(28.dp))
                .background(
                    if (dragLocked) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    else MaterialTheme.colorScheme.surfaceContainerHigh
                )
                .border(
                    width = 1.dp,
                    color = if (dragLocked) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outlineVariant,
                    shape = RoundedCornerShape(28.dp)
                )
                .pointerInput(settings.trackpadSensitivity, settings.scrollSensitivity, settings.invertScroll) {
                    var lastSingleTapTime = 0L
                    var lastSingleTapPos = Offset.Zero

                    awaitEachGesture {
                        val firstDown = awaitFirstDown(requireUnconsumed = false)
                        val startTime = System.currentTimeMillis()
                        var maxPointers = 1
                        var totalMove = 0f
                        var lastSinglePos = firstDown.position

                        // Double-tap-and-drag (classic laptop gesture)
                        val isQuickSecondTap =
                            (startTime - lastSingleTapTime) < 280L &&
                                hypot(
                                    firstDown.position.x - lastSingleTapPos.x,
                                    firstDown.position.y - lastSingleTapPos.y
                                ) < 60f
                        var tapDragging = false
                        var movedAfterTap = false

                        // Multi-finger tracking
                        var lastTwoAvg: Offset? = null
                        var lastTwoDist: Float? = null
                        var pinchAccum = 0f
                        var isPinching = false

                        var multiStartAvg: Offset? = null
                        var multiEndAvg: Offset? = null
                        var multiGestureFired = false

                        do {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.size > maxPointers) maxPointers = pressed.size

                            when {
                                // 3 or 4 finger swipe gestures (Windows Precision Touchpad)
                                pressed.size >= 3 -> {
                                    val count = pressed.size
                                    val avg = pressed.fold(Offset.Zero) { acc, c -> acc + c.position } / count.toFloat()
                                    if (multiStartAvg == null) multiStartAvg = avg
                                    multiEndAvg = avg
                                    totalMove += 1f

                                    val start = multiStartAvg!!
                                    val dx = avg.x - start.x
                                    val dy = avg.y - start.y
                                    val swipeThreshold = 85f
                                    if (!multiGestureFired && (abs(dx) > swipeThreshold || abs(dy) > swipeThreshold)) {
                                        multiGestureFired = true
                                        pulse()
                                        if (abs(dy) >= abs(dx)) {
                                            if (dy < 0) {
                                                // 3-finger swipe up -> Task View
                                                client.keyTap(keyName = "tab", modifiers = listOf(WinVk.META))
                                                showHint("Task View")
                                            } else {
                                                // 3-finger swipe down -> Show Desktop
                                                client.keyTap(keyName = "d", modifiers = listOf(WinVk.META))
                                                showHint("Show Desktop")
                                            }
                                        } else {
                                            if (count >= 4) {
                                                // 4-finger swipe left/right -> Switch Virtual Desktop
                                                val dirKey = if (dx > 0) "right" else "left"
                                                client.keyTap(keyName = dirKey, modifiers = listOf(WinVk.META, WinVk.CTRL))
                                                showHint(if (dx > 0) "Next Desktop" else "Prev Desktop")
                                            } else {
                                                // 3-finger swipe left/right -> Switch Apps (Alt+Tab)
                                                if (dx > 0) {
                                                    client.keyTap(keyName = "tab", modifiers = listOf(WinVk.ALT))
                                                    showHint("Next App")
                                                } else {
                                                    client.keyTap(keyName = "tab", modifiers = listOf(WinVk.ALT, WinVk.SHIFT))
                                                    showHint("Prev App")
                                                }
                                            }
                                        }
                                    }
                                    pressed.forEach { it.consume() }
                                }

                                // 2-finger scroll & pinch-to-zoom
                                pressed.size == 2 && maxPointers == 2 -> {
                                    val p0 = pressed[0].position
                                    val p1 = pressed[1].position
                                    val avg = (p0 + p1) / 2f
                                    val dist = hypot(p1.x - p0.x, p1.y - p0.y)

                                    val prevAvg = lastTwoAvg
                                    val prevDist = lastTwoDist
                                    if (prevAvg != null && prevDist != null) {
                                        val deltaDist = dist - prevDist
                                        val deltaAvg = avg - prevAvg
                                        totalMove += abs(deltaAvg.x) + abs(deltaAvg.y) + abs(deltaDist)

                                        // Pinch threshold detects intentional zoom vs scroll
                                        if (abs(deltaDist) > 6f && abs(deltaDist) > (abs(deltaAvg.x) + abs(deltaAvg.y)) * 0.9f) {
                                            isPinching = true
                                        }

                                        if (isPinching) {
                                            pinchAccum += deltaDist
                                            if (abs(pinchAccum) >= 34f) {
                                                val zoomSteps = if (pinchAccum > 0) 1f else -1f
                                                pinchAccum = 0f
                                                // Ctrl + Scroll wheel zooms in browsers/editors/apps
                                                client.keyState(keyCode = WinVk.CTRL, down = true)
                                                client.scroll(0f, zoomSteps)
                                                client.keyState(keyCode = WinVk.CTRL, down = false)
                                                showHint(if (zoomSteps > 0) "Zoom In" else "Zoom Out")
                                            }
                                        } else {
                                            val dir = if (settings.invertScroll) 1f else -1f
                                            val sx = deltaAvg.x * 0.045f * settings.scrollSensitivity * -dir
                                            val sy = deltaAvg.y * 0.045f * settings.scrollSensitivity * dir
                                            if (abs(sx) > 0.005f || abs(sy) > 0.005f) {
                                                client.scroll(sx, sy)
                                            }
                                        }
                                    }
                                    lastTwoAvg = avg
                                    lastTwoDist = dist
                                    pressed.forEach { it.consume() }
                                }

                                // 1-finger move / double-tap-and-drag
                                pressed.size == 1 && maxPointers == 1 -> {
                                    val cur = pressed[0]
                                    val delta = cur.position - lastSinglePos
                                    lastSinglePos = cur.position
                                    val dist = abs(delta.x) + abs(delta.y)
                                    if (dist > 0.25f) {
                                        totalMove += dist
                                        movedAfterTap = true
                                        if (isQuickSecondTap && !tapDragging && totalMove > 8f) {
                                            tapDragging = true
                                            pulse()
                                            client.mouseButton("left", "down")
                                            showHint("Dragging")
                                        }
                                        // Gentle laptop-style acceleration curve
                                        val speed = hypot(delta.x, delta.y)
                                        val accel = (1f + (speed / 28f).coerceAtMost(0.95f)) * settings.trackpadSensitivity
                                        client.moveMouse(delta.x * accel, delta.y * accel)
                                    }
                                    cur.consume()
                                }

                                else -> {
                                    lastTwoAvg = null
                                    lastTwoDist = null
                                }
                            }
                        } while (pressed.isNotEmpty())

                        // Always release double-tap-drag on lift
                        if (tapDragging) {
                            client.mouseButton("left", "up")
                            lastSingleTapTime = 0L
                            return@awaitEachGesture
                        }

                        val elapsed = System.currentTimeMillis() - startTime
                        if (!multiGestureFired && elapsed < 260L && totalMove < 24f) {
                            pulse()
                            when {
                                maxPointers >= 4 -> {
                                    client.keyTap(keyName = "a", modifiers = listOf(WinVk.META))
                                    showHint("Quick Settings")
                                }
                                maxPointers == 3 -> {
                                    client.mouseButton("middle", "click")
                                    showHint("Middle Click")
                                }
                                maxPointers == 2 -> {
                                    client.mouseButton("right", "click")
                                    showHint("Right Click")
                                }
                                else -> {
                                    if (isQuickSecondTap && !movedAfterTap) {
                                        client.mouseButton("left", "double_click")
                                        lastSingleTapTime = 0L
                                        showHint("Double Click")
                                    } else {
                                        client.mouseButton("left", "click")
                                        lastSingleTapTime = System.currentTimeMillis()
                                        lastSingleTapPos = firstDown.position
                                    }
                                }
                            }
                        } else if (maxPointers == 1) {
                            lastSingleTapTime = 0L
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(horizontal = 24.dp)
            ) {
                Icon(
                    imageVector = if (airMouseActive) Icons.Outlined.Sensors else Icons.Outlined.TouchApp,
                    contentDescription = null,
                    modifier = Modifier.size(36.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = when {
                        lastGestureHint != null -> lastGestureHint!!
                        airMouseActive -> "Air Mouse active — move phone to steer"
                        dragLocked -> "Drag lock ON — slide to drag"
                        else -> "1f tap/dbl-drag · 2f right-click/scroll/pinch · 3f swap apps"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (lastGestureHint != null) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                )
            }
        }

        // Physical-style Left / Middle / Right buttons
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            FilledTonalButton(
                onClick = {
                    pulse()
                    if (dragLocked) {
                        dragLocked = false
                        client.mouseButton("left", "up")
                    } else {
                        client.mouseButton("left", "click")
                    }
                },
                modifier = Modifier
                    .weight(1.3f)
                    .fillMaxHeight(),
                shape = RoundedCornerShape(20.dp)
            ) { Text("Left") }

            OutlinedButton(
                onClick = { pulse(); client.mouseButton("middle", "click") },
                modifier = Modifier
                    .weight(0.7f)
                    .fillMaxHeight(),
                shape = RoundedCornerShape(20.dp),
                contentPadding = PaddingValues(0.dp)
            ) { Text("Mid") }

            FilledTonalButton(
                onClick = { pulse(); client.mouseButton("right", "click") },
                modifier = Modifier
                    .weight(1.3f)
                    .fillMaxHeight(),
                shape = RoundedCornerShape(20.dp)
            ) { Text("Right") }
        }
    }
}
