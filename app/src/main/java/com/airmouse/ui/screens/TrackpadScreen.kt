package com.airmouse.ui.screens

import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import com.airmouse.data.AppSettings
import com.airmouse.input.WinVk
import com.airmouse.net.AirMouseClient
import com.airmouse.ui.theme.LocalIsNothingTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin

private enum class TwoFingerMode { NONE, SCROLL, PINCH }

private data class WaveRipple(
    val x: Float,
    val y: Float,
    val bornAtMs: Long,
    val maxRadius: Float = 165f
)

private data class TrailPoint(
    val pointerId: Long,
    val x: Float,
    val y: Float,
    val bornAtMs: Long
)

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
    val isNothing = LocalIsNothingTheme.current
    var dragLocked by remember { mutableStateOf(false) }
    var lastGestureHint by remember { mutableStateOf<String?>(null) }

    // Multi-touch visual state: supports up to 4 simultaneous glowing balls, trails & ripples
    val activeTouches = remember { mutableStateMapOf<Long, Offset>() }
    val ripples = remember { mutableStateListOf<WaveRipple>() }
    val trails = remember { mutableStateListOf<TrailPoint>() }
    val lastSpawnByPointer = remember { mutableMapOf<Long, Long>() }
    var frameClockMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    fun pulse() {
        if (settings.hapticFeedback) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    fun showHint(label: String) {
        lastGestureHint = label
    }

    fun recordPointerVisual(id: Long, pos: Offset, forceRipple: Boolean = false) {
        val now = System.currentTimeMillis()
        activeTouches[id] = pos
        trails.add(TrailPoint(id, pos.x, pos.y, now))
        if (trails.size > 96) {
            repeat(trails.size - 96) { trails.removeAt(0) }
        }
        val prevSpawn = lastSpawnByPointer[id] ?: 0L
        if (forceRipple || (now - prevSpawn) > 150L) {
            lastSpawnByPointer[id] = now
            ripples.add(WaveRipple(pos.x, pos.y, now, if (forceRipple) 190f else 120f))
            if (ripples.size > 24) ripples.removeAt(0)
        }
    }

    LaunchedEffect(Unit) {
        while (isActive) {
            val now = System.currentTimeMillis()
            if (ripples.isNotEmpty() || trails.isNotEmpty() || activeTouches.isNotEmpty()) {
                frameClockMs = now
                ripples.removeAll { now - it.bornAtMs > 620L }
                trails.removeAll { now - it.bornAtMs > 380L }
                delay(16L)
            } else {
                delay(40L)
            }
        }
    }

    LaunchedEffect(lastGestureHint) {
        if (lastGestureHint != null) {
            delay(1100L)
            lastGestureHint = null
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            activeTouches.clear()
            if (dragLocked) client.mouseButton("left", "up")
        }
    }

    val waveColor = MaterialTheme.colorScheme.primary
    val secondaryColor = MaterialTheme.colorScheme.onSurface
    val dotColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = if (isNothing) 0.24f else 0.14f)
    val padShape = RoundedCornerShape(if (isNothing) 18.dp else 28.dp)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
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
                label = { Text(if (gyroAvailable) "Air Mouse" else "No Gyro", maxLines = 1) },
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
                    label = { Text("Recenter", maxLines = 1) },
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
                label = { Text("Drag", maxLines = 1) },
                leadingIcon = {
                    Icon(Icons.Outlined.PanTool, null, modifier = Modifier.size(18.dp))
                }
            )
            Spacer(Modifier.weight(1f))
            IconButton(onClick = onOpenSettings) {
                Icon(Icons.Outlined.Tune, contentDescription = "Settings")
            }
        }

        // Precision Touchpad with up to 4-finger glowing orbs, wavy trails & ripples
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(padShape)
                .background(
                    if (dragLocked) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                    else MaterialTheme.colorScheme.surfaceContainerHigh
                )
                .border(
                    width = 1.dp,
                    color = if (dragLocked) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outlineVariant,
                    shape = padShape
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
                        recordPointerVisual(firstDown.id.value, firstDown.position, forceRipple = true)

                        val isQuickSecondTap =
                            (startTime - lastSingleTapTime) < 280L &&
                                hypot(
                                    firstDown.position.x - lastSingleTapPos.x,
                                    firstDown.position.y - lastSingleTapPos.y
                                ) < 60f
                        var tapDragging = false
                        var movedAfterTap = false

                        var lastTwoAvg: Offset? = null
                        var lastTwoDist: Float? = null
                        var twoFingerMode = TwoFingerMode.NONE
                        var cumPan = 0f
                        var cumDistDelta = 0f
                        var pinchAccum = 0f

                        var multiStartAvg: Offset? = null
                        var multiGestureFired = false

                        try {
                            do {
                                val event = awaitPointerEvent()
                                val pressed = event.changes.filter { it.pressed }
                                if (pressed.size > maxPointers) maxPointers = pressed.size

                                // Sync up to 4 live finger balls
                                val liveIds = pressed.take(4).map { it.id.value }.toSet()
                                activeTouches.keys.toList().forEach { id ->
                                    if (id !in liveIds) {
                                        activeTouches.remove(id)
                                        lastSpawnByPointer.remove(id)
                                    }
                                }
                                pressed.take(4).forEach { ch ->
                                    val isNew = !activeTouches.containsKey(ch.id.value)
                                    recordPointerVisual(ch.id.value, ch.position, forceRipple = isNew)
                                }

                                when {
                                    // 3 or 4 finger swipes
                                    pressed.size >= 3 -> {
                                        val count = pressed.size
                                        val avg = pressed.fold(Offset.Zero) { acc, c -> acc + c.position } / count.toFloat()
                                        if (multiStartAvg == null) multiStartAvg = avg
                                        totalMove += 1f

                                        val start = multiStartAvg!!
                                        val dx = avg.x - start.x
                                        val dy = avg.y - start.y
                                        val swipeThreshold = 85f
                                        if (!multiGestureFired && (abs(dx) > swipeThreshold || abs(dy) > swipeThreshold)) {
                                            multiGestureFired = true
                                            pulse()
                                            pressed.take(4).forEach { ch ->
                                                recordPointerVisual(ch.id.value, ch.position, forceRipple = true)
                                            }
                                            if (abs(dy) >= abs(dx)) {
                                                if (dy < 0) {
                                                    client.keyTap(keyName = "tab", modifiers = listOf(WinVk.META))
                                                    showHint("Task View")
                                                } else {
                                                    client.keyTap(keyName = "d", modifiers = listOf(WinVk.META))
                                                    showHint("Show Desktop")
                                                }
                                            } else {
                                                if (count >= 4) {
                                                    val dirKey = if (dx > 0) "right" else "left"
                                                    client.keyTap(keyName = dirKey, modifiers = listOf(WinVk.META, WinVk.CTRL))
                                                    showHint(if (dx > 0) "Next Desktop" else "Prev Desktop")
                                                } else {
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

                                    // 2-finger scroll OR pinch-to-zoom (strictly locked once decided)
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
                                            val panMag = hypot(deltaAvg.x, deltaAvg.y)
                                            totalMove += panMag + abs(deltaDist)

                                            if (twoFingerMode == TwoFingerMode.NONE) {
                                                cumPan += panMag
                                                cumDistDelta += deltaDist
                                                if (abs(cumDistDelta) > 28f && abs(cumDistDelta) > cumPan * 1.45f) {
                                                    twoFingerMode = TwoFingerMode.PINCH
                                                } else if (cumPan > 16f) {
                                                    twoFingerMode = TwoFingerMode.SCROLL
                                                }
                                            }

                                            if (twoFingerMode == TwoFingerMode.PINCH) {
                                                pinchAccum += deltaDist
                                                if (abs(pinchAccum) >= 38f) {
                                                    val zoomSteps = if (pinchAccum > 0) 1f else -1f
                                                    pinchAccum = 0f
                                                    client.keyState(keyCode = WinVk.CTRL, down = true)
                                                    client.scroll(0f, zoomSteps)
                                                    client.keyState(keyCode = WinVk.CTRL, down = false)
                                                    showHint(if (zoomSteps > 0) "Zoom In" else "Zoom Out")
                                                }
                                            } else if (twoFingerMode == TwoFingerMode.SCROLL) {
                                                val dir = if (settings.invertScroll) 1f else -1f
                                                val sx = deltaAvg.x * 0.045f * settings.scrollSensitivity * -dir
                                                val sy = deltaAvg.y * 0.045f * settings.scrollSensitivity * dir
                                                if (abs(sx) > 0.004f || abs(sy) > 0.004f) {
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
                        } finally {
                            activeTouches.clear()
                            lastSpawnByPointer.clear()
                        }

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
                }
        ) {
            // Dot grid + multi-finger glowing orbs, wavy trails, connecting waves & expanding ripples
            Canvas(modifier = Modifier.fillMaxSize()) {
                val now = frameClockMs
                val step = if (isNothing) 22.dp.toPx() else 34.dp.toPx()
                var y = step / 2f
                while (y < size.height) {
                    var x = step / 2f
                    while (x < size.width) {
                        drawCircle(color = dotColor, radius = if (isNothing) 2f else 1.6f, center = Offset(x, y))
                        x += step
                    }
                    y += step
                }

                // Expanding concentric wave ripples for every finger
                for (r in ripples) {
                    val age = ((now - r.bornAtMs) / 620f).coerceIn(0f, 1f)
                    val eased = 1f - (1f - age) * (1f - age)
                    val radius = 14f + eased * r.maxRadius
                    val alpha = (1f - age) * 0.40f
                    drawCircle(
                        color = waveColor.copy(alpha = alpha),
                        radius = radius,
                        center = Offset(r.x, r.y),
                        style = Stroke(width = (3f * (1f - age * 0.6f)).dp.toPx())
                    )
                    if (age > 0.14f) {
                        drawCircle(
                            color = waveColor.copy(alpha = alpha * 0.52f),
                            radius = radius * 0.62f,
                            center = Offset(r.x, r.y),
                            style = Stroke(width = 1.4.dp.toPx())
                        )
                    }
                }

                // Per-finger wavy ribbon trails (up to 4 simultaneous fingers!)
                val grouped = trails.groupBy { it.pointerId }
                for ((_, pts) in grouped) {
                    if (pts.size < 2) continue
                    val path = Path()
                    val first = pts.first()
                    path.moveTo(first.x, first.y)
                    for (i in 1 until pts.size) {
                        val prev = pts[i - 1]
                        val cur = pts[i]
                        val age = ((now - cur.bornAtMs) / 380f).coerceIn(0f, 1f)
                        val waveOffset = sin((i * 0.9f + now * 0.015f).toDouble()).toFloat() * 5.2f * (1f - age)
                        val midX = (prev.x + cur.x) / 2f
                        val midY = (prev.y + cur.y) / 2f + waveOffset
                        path.quadraticTo(prev.x, prev.y, midX, midY)
                    }
                    val last = pts.last()
                    val headAge = ((now - last.bornAtMs) / 380f).coerceIn(0f, 1f)
                    val headAlpha = (1f - headAge).coerceIn(0f, 1f)
                    drawPath(
                        path = path,
                        color = waveColor.copy(alpha = 0.50f * headAlpha),
                        style = Stroke(width = 3.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                }

                // Subtle connecting wave line when 2-4 fingers are on the pad simultaneously
                val livePositions = activeTouches.values.toList()
                if (livePositions.size >= 2) {
                    for (i in 0 until livePositions.size - 1) {
                        drawLine(
                            color = waveColor.copy(alpha = 0.25f),
                            start = livePositions[i],
                            end = livePositions[i + 1],
                            strokeWidth = 1.6.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }
                }

                // Crisp glowing orb ball under EACH active finger (up to 4!)
                for (pos in livePositions) {
                    drawCircle(
                        color = waveColor.copy(alpha = 0.22f),
                        radius = 24.dp.toPx(),
                        center = pos
                    )
                    drawCircle(
                        color = waveColor.copy(alpha = 0.85f),
                        radius = 11.dp.toPx(),
                        center = pos
                    )
                    drawCircle(
                        color = secondaryColor.copy(alpha = if (isNothing) 0.95f else 0.35f),
                        radius = 4.dp.toPx(),
                        center = pos
                    )
                }
            }

            // Minimal floating pill (only on active mode or gesture trigger)
            val pillText = lastGestureHint
                ?: if (airMouseActive) "AIR MOUSE"
                else if (dragLocked) "DRAG LOCK"
                else null

            androidx.compose.animation.AnimatedVisibility(
                visible = pillText != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 14.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(if (isNothing) 10.dp else 16.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.92f)
                ) {
                    Text(
                        text = pillText.orEmpty(),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }
            }
        }

        // Physical-style Left / Middle / Right buttons
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(58.dp),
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
                shape = RoundedCornerShape(if (isNothing) 12.dp else 20.dp)
            ) { Text("Left", maxLines = 1) }

            OutlinedButton(
                onClick = { pulse(); client.mouseButton("middle", "click") },
                modifier = Modifier
                    .weight(0.7f)
                    .fillMaxHeight(),
                shape = RoundedCornerShape(if (isNothing) 12.dp else 20.dp),
                contentPadding = PaddingValues(0.dp)
            ) { Text("Mid", maxLines = 1) }

            FilledTonalButton(
                onClick = { pulse(); client.mouseButton("right", "click") },
                modifier = Modifier
                    .weight(1.3f)
                    .fillMaxHeight(),
                shape = RoundedCornerShape(if (isNothing) 12.dp else 20.dp)
            ) { Text("Right", maxLines = 1) }
        }
    }
}
