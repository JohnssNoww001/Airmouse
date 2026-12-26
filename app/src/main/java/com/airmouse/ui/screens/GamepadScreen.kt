package com.airmouse.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.airmouse.input.GamepadButtons
import com.airmouse.net.AirMouseClient
import com.airmouse.ui.theme.LocalIsNothingTheme
import kotlin.math.hypot

@Composable
fun GamepadScreen(
    client: AirMouseClient,
    hasGamepadDriver: Boolean?
) {
    val isNothing = LocalIsNothingTheme.current
    var buttons by remember { mutableIntStateOf(0) }
    var lx by remember { mutableStateOf(0f) }
    var ly by remember { mutableStateOf(0f) }
    var rx by remember { mutableStateOf(0f) }
    var ry by remember { mutableStateOf(0f) }
    var lt by remember { mutableIntStateOf(0) }
    var rt by remember { mutableIntStateOf(0) }

    fun pushState(
        b: Int = buttons,
        nLx: Float = lx,
        nLy: Float = ly,
        nRx: Float = rx,
        nRy: Float = ry,
        nLt: Int = lt,
        nRt: Int = rt
    ) {
        buttons = b
        lx = nLx; ly = nLy
        rx = nRx; ry = nRy
        lt = nLt; rt = nRt
        client.gamepadState(
            buttons = b,
            lx = (nLx * 32767f).toInt().coerceIn(-32767, 32767).toShort(),
            ly = (-nLy * 32767f).toInt().coerceIn(-32767, 32767).toShort(),
            rx = (nRx * 32767f).toInt().coerceIn(-32767, 32767).toShort(),
            ry = (-nRy * 32767f).toInt().coerceIn(-32767, 32767).toShort(),
            lt = nLt,
            rt = nRt
        )
    }

    fun setButton(mask: Int, down: Boolean) {
        val next = if (down) buttons or mask else buttons and mask.inv()
        if (next != buttons) pushState(b = next)
    }

    DisposableEffect(Unit) {
        onDispose {
            client.gamepadState(0, 0, 0, 0, 0, 0, 0)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (hasGamepadDriver == false) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = RoundedCornerShape(if (isNothing) 8.dp else 14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Outlined.Info, null, modifier = Modifier.size(16.dp))
                    Text(
                        "Install ViGEmBus on PC for virtual Xbox 360 controller.",
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1
                    )
                }
            }
        }

        BoxWithConstraints(modifier = Modifier.fillMaxWidth().weight(1f)) {
            val isWide = maxWidth > maxHeight
            if (isWide) {
                // LANDSCAPE: Classic wide console layout with top trigger/menu row
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            HoldButton("LT", (lt > 0), Modifier.width(72.dp).height(40.dp), isNothing) { down ->
                                pushState(nLt = if (down) 255 else 0)
                            }
                            HoldButton("LB", (buttons and GamepadButtons.LB) != 0, Modifier.width(72.dp).height(40.dp), isNothing) { down ->
                                setButton(GamepadButtons.LB, down)
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            HoldButton("Back", (buttons and GamepadButtons.BACK) != 0, Modifier.width(60.dp).height(34.dp), isNothing) { down ->
                                setButton(GamepadButtons.BACK, down)
                            }
                            HoldButton("Xbox", (buttons and GamepadButtons.GUIDE) != 0, Modifier.width(60.dp).height(34.dp), isNothing) { down ->
                                setButton(GamepadButtons.GUIDE, down)
                            }
                            HoldButton("Start", (buttons and GamepadButtons.START) != 0, Modifier.width(60.dp).height(34.dp), isNothing) { down ->
                                setButton(GamepadButtons.START, down)
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            HoldButton("RB", (buttons and GamepadButtons.RB) != 0, Modifier.width(72.dp).height(40.dp), isNothing) { down ->
                                setButton(GamepadButtons.RB, down)
                            }
                            HoldButton("RT", (rt > 0), Modifier.width(72.dp).height(40.dp), isNothing) { down ->
                                pushState(nRt = if (down) 255 else 0)
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(18.dp)
                        ) {
                            VirtualThumbstick(size = 132.dp, isNothing = isNothing, onChange = { x, y -> pushState(nLx = x, nLy = y) })
                            DPad(buttons = buttons, btnSize = 46.dp, isNothing = isNothing, onSet = ::setButton)
                        }

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(18.dp)
                        ) {
                            VirtualThumbstick(size = 118.dp, isNothing = isNothing, onChange = { x, y -> pushState(nRx = x, nRy = y) })
                            AbxyCluster(buttons = buttons, btnSize = 50.dp, isNothing = isNothing, onSet = ::setButton)
                        }
                    }
                }
            } else {
                // PORTRAIT: Fill the upper-middle space cleanly with LT/RT/LB/RB & Back/Xbox/Start (zero clipping!)
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = 8.dp),
                    verticalArrangement = Arrangement.SpaceEvenly
                ) {
                    // Shoulder & Center Control Deck right in the empty middle area above the sticks
                    Surface(
                        shape = RoundedCornerShape(if (isNothing) 14.dp else 24.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = androidx.compose.foundation.BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            // Row 1: Triggers (LT / RT)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                HoldButton("LT", (lt > 0), Modifier.weight(1f).height(52.dp), isNothing) { down ->
                                    pushState(nLt = if (down) 255 else 0)
                                }
                                HoldButton("RT", (rt > 0), Modifier.weight(1f).height(52.dp), isNothing) { down ->
                                    pushState(nRt = if (down) 255 else 0)
                                }
                            }

                            // Row 2: Bumpers (LB / RB)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                HoldButton("LB", (buttons and GamepadButtons.LB) != 0, Modifier.weight(1f).height(46.dp), isNothing) { down ->
                                    setButton(GamepadButtons.LB, down)
                                }
                                HoldButton("RB", (buttons and GamepadButtons.RB) != 0, Modifier.weight(1f).height(46.dp), isNothing) { down ->
                                    setButton(GamepadButtons.RB, down)
                                }
                            }

                            // Row 3: Back / Xbox Guide / Start
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                HoldButton("Back", (buttons and GamepadButtons.BACK) != 0, Modifier.weight(1f).height(42.dp), isNothing) { down ->
                                    setButton(GamepadButtons.BACK, down)
                                }
                                HoldButton("Xbox", (buttons and GamepadButtons.GUIDE) != 0, Modifier.weight(0.9f).height(46.dp), isNothing) { down ->
                                    setButton(GamepadButtons.GUIDE, down)
                                }
                                HoldButton("Start", (buttons and GamepadButtons.START) != 0, Modifier.weight(1f).height(42.dp), isNothing) { down ->
                                    setButton(GamepadButtons.START, down)
                                }
                            }
                        }
                    }

                    // Thumbsticks row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            VirtualThumbstick(size = 124.dp, isNothing = isNothing, onChange = { x, y -> pushState(nLx = x, nLy = y) })
                            Spacer(Modifier.height(4.dp))
                            Text("LS", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            VirtualThumbstick(size = 124.dp, isNothing = isNothing, onChange = { x, y -> pushState(nRx = x, nRy = y) })
                            Spacer(Modifier.height(4.dp))
                            Text("RS", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }

                    // Lower thumb zone: D-Pad & ABXY
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        DPad(buttons = buttons, btnSize = 50.dp, isNothing = isNothing, onSet = ::setButton)
                        AbxyCluster(buttons = buttons, btnSize = 52.dp, isNothing = isNothing, onSet = ::setButton)
                    }
                }
            }
        }
    }
}

@Composable
private fun VirtualThumbstick(
    size: Dp,
    isNothing: Boolean,
    onChange: (Float, Float) -> Unit
) {
    var knob by remember { mutableStateOf(Offset.Zero) }
    val baseColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val ringColor = MaterialTheme.colorScheme.outlineVariant
    val knobColor = MaterialTheme.colorScheme.primary
    val innerDot = MaterialTheme.colorScheme.onPrimary

    Canvas(
        modifier = Modifier
            .size(size)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val radius = (this.size.width / 2f) * 0.72f
                    val center = Offset(this.size.width / 2f, this.size.height / 2f)
                    val pointerId = down.id

                    fun update(pos: Offset) {
                        val delta = pos - center
                        val dist = hypot(delta.x, delta.y)
                        val clamped = if (dist > radius && dist > 0f) delta * (radius / dist) else delta
                        knob = clamped
                        onChange(
                            (clamped.x / radius).coerceIn(-1f, 1f),
                            (clamped.y / radius).coerceIn(-1f, 1f)
                        )
                    }

                    update(down.position)
                    down.consume()

                    do {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                        if (!change.pressed) break
                        update(change.position)
                        change.consume()
                    } while (true)

                    knob = Offset.Zero
                    onChange(0f, 0f)
                }
            }
    ) {
        val center = Offset(this.size.width / 2f, this.size.height / 2f)
        val outerR = this.size.minDimension / 2f
        drawCircle(color = baseColor, radius = outerR, center = center)
        drawCircle(
            color = ringColor,
            radius = outerR - 2f,
            center = center,
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = if (isNothing) 2f else 3f)
        )
        if (isNothing) {
            // Subtle Nothing-style inner ring
            drawCircle(
                color = ringColor.copy(alpha = 0.5f),
                radius = outerR * 0.65f,
                center = center,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.5f)
            )
        }
        drawCircle(color = knobColor.copy(alpha = 0.90f), radius = outerR * 0.36f, center = center + knob)
        if (isNothing) {
            drawCircle(color = innerDot.copy(alpha = 0.85f), radius = 4.dp.toPx(), center = center + knob)
        }
    }
}

@Composable
private fun DPad(buttons: Int, btnSize: Dp, isNothing: Boolean, onSet: (Int, Boolean) -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        HoldButton("▲", (buttons and GamepadButtons.UP) != 0, Modifier.size(btnSize), isNothing) { onSet(GamepadButtons.UP, it) }
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            HoldButton("◄", (buttons and GamepadButtons.LEFT) != 0, Modifier.size(btnSize), isNothing) { onSet(GamepadButtons.LEFT, it) }
            Box(
                modifier = Modifier
                    .size(btnSize * 0.72f)
                    .align(Alignment.CenterVertically)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainer)
            )
            HoldButton("►", (buttons and GamepadButtons.RIGHT) != 0, Modifier.size(btnSize), isNothing) { onSet(GamepadButtons.RIGHT, it) }
        }
        HoldButton("▼", (buttons and GamepadButtons.DOWN) != 0, Modifier.size(btnSize), isNothing) { onSet(GamepadButtons.DOWN, it) }
    }
}

@Composable
private fun AbxyCluster(buttons: Int, btnSize: Dp, isNothing: Boolean, onSet: (Int, Boolean) -> Unit) {
    val red = if (isNothing) Color(0xFFD71921) else Color(0xFFEF5350)
    val mono = MaterialTheme.colorScheme.onSurface
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        RoundHoldButton("Y", if (isNothing) mono else Color(0xFFE3B341), btnSize, isNothing, (buttons and GamepadButtons.Y) != 0) { onSet(GamepadButtons.Y, it) }
        Row(horizontalArrangement = Arrangement.spacedBy(26.dp)) {
            RoundHoldButton("X", if (isNothing) mono else Color(0xFF4C9AFF), btnSize, isNothing, (buttons and GamepadButtons.X) != 0) { onSet(GamepadButtons.X, it) }
            RoundHoldButton("B", red, btnSize, isNothing, (buttons and GamepadButtons.B) != 0) { onSet(GamepadButtons.B, it) }
        }
        RoundHoldButton("A", if (isNothing) mono else Color(0xFF4CAF50), btnSize, isNothing, (buttons and GamepadButtons.A) != 0) { onSet(GamepadButtons.A, it) }
    }
}

@Composable
private fun RoundHoldButton(
    label: String,
    accent: Color,
    size: Dp,
    isNothing: Boolean,
    pressed: Boolean,
    onState: (Boolean) -> Unit
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(
                when {
                    pressed -> accent
                    isNothing -> MaterialTheme.colorScheme.surfaceContainerHigh
                    else -> accent.copy(alpha = 0.22f)
                }
            )
            .border(
                width = if (isNothing) 1.5.dp else 2.dp,
                color = if (isNothing) accent.copy(alpha = if (pressed) 1f else 0.5f) else accent.copy(alpha = 0.7f),
                shape = CircleShape
            )
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    onState(true)
                    do {
                        val e = awaitPointerEvent()
                        val ch = e.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) break
                        ch.consume()
                    } while (true)
                    onState(false)
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            fontWeight = FontWeight.Bold,
            fontSize = 18.sp,
            color = if (pressed) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun HoldButton(
    label: String,
    pressed: Boolean,
    modifier: Modifier = Modifier,
    isNothing: Boolean = false,
    onState: (Boolean) -> Unit
) {
    val shape = RoundedCornerShape(if (isNothing) 10.dp else 14.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(
                if (pressed) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.surfaceContainerHigh
            )
            .border(
                width = 1.dp,
                color = if (pressed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                shape = shape
            )
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    onState(true)
                    do {
                        val e = awaitPointerEvent()
                        val ch = e.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) break
                        ch.consume()
                    } while (true)
                    onState(false)
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            fontSize = 13.sp,
            maxLines = 1,
            fontWeight = FontWeight.SemiBold,
            color = if (pressed) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
        )
    }
}
