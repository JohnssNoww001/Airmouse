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
import kotlin.math.hypot

@Composable
fun GamepadScreen(
    client: AirMouseClient,
    hasGamepadDriver: Boolean?
) {
    var buttons by remember { mutableIntStateOf(0) }
    var lx by remember { mutableStateOf(0f) } // -1..1
    var ly by remember { mutableStateOf(0f) }
    var rx by remember { mutableStateOf(0f) }
    var ry by remember { mutableStateOf(0f) }
    var lt by remember { mutableIntStateOf(0) } // 0..255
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
            ly = (-nLy * 32767f).toInt().coerceIn(-32767, 32767).toShort(), // screen down = -Y on Xbox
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
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Outlined.Info, null, modifier = Modifier.size(18.dp))
                    Text(
                        "Install ViGEmBus on your PC to enable the virtual Xbox 360 controller.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }

        // Triggers & Bumpers row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                HoldButton("LT", (lt > 0), Modifier.width(64.dp).height(42.dp)) { down ->
                    pushState(nLt = if (down) 255 else 0)
                }
                HoldButton("LB", (buttons and GamepadButtons.LB) != 0, Modifier.width(64.dp).height(42.dp)) { down ->
                    setButton(GamepadButtons.LB, down)
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                HoldButton("Back", (buttons and GamepadButtons.BACK) != 0, Modifier.width(56.dp).height(36.dp)) { down ->
                    setButton(GamepadButtons.BACK, down)
                }
                HoldButton("Xbox", (buttons and GamepadButtons.GUIDE) != 0, Modifier.width(56.dp).height(36.dp)) { down ->
                    setButton(GamepadButtons.GUIDE, down)
                }
                HoldButton("Start", (buttons and GamepadButtons.START) != 0, Modifier.width(56.dp).height(36.dp)) { down ->
                    setButton(GamepadButtons.START, down)
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                HoldButton("RB", (buttons and GamepadButtons.RB) != 0, Modifier.width(64.dp).height(42.dp)) { down ->
                    setButton(GamepadButtons.RB, down)
                }
                HoldButton("RT", (rt > 0), Modifier.width(64.dp).height(42.dp)) { down ->
                    pushState(nRt = if (down) 255 else 0)
                }
            }
        }

        // Main multi-touch control area
        BoxWithConstraints(modifier = Modifier.fillMaxWidth().weight(1f)) {
            val isWide = maxWidth > maxHeight
            if (isWide) {
                // Landscape layout: classic console layout
                Row(
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Left side: Left stick + D-Pad
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        VirtualThumbstick(size = 136.dp, onChange = { x, y -> pushState(nLx = x, nLy = y) })
                        DPad(buttons = buttons, onSet = ::setButton)
                    }

                    // Right side: Right stick + ABXY
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        VirtualThumbstick(size = 118.dp, onChange = { x, y -> pushState(nRx = x, nRy = y) })
                        AbxyCluster(buttons = buttons, onSet = ::setButton)
                    }
                }
            } else {
                // Portrait layout: stacked cleanly with generous touch targets
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.SpaceEvenly
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        DPad(buttons = buttons, onSet = ::setButton)
                        AbxyCluster(buttons = buttons, onSet = ::setButton)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            VirtualThumbstick(size = 134.dp, onChange = { x, y -> pushState(nLx = x, nLy = y) })
                            Spacer(Modifier.height(4.dp))
                            Text("LS", style = MaterialTheme.typography.labelSmall)
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            VirtualThumbstick(size = 134.dp, onChange = { x, y -> pushState(nRx = x, nRy = y) })
                            Spacer(Modifier.height(4.dp))
                            Text("RS", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VirtualThumbstick(
    size: Dp,
    onChange: (Float, Float) -> Unit
) {
    var knob by remember { mutableStateOf(Offset.Zero) }
    val baseColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val ringColor = MaterialTheme.colorScheme.outlineVariant
    val knobColor = MaterialTheme.colorScheme.primary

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
        drawCircle(color = ringColor, radius = outerR - 2f, center = center, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 3f))
        drawCircle(color = knobColor.copy(alpha = 0.88f), radius = outerR * 0.36f, center = center + knob)
    }
}

@Composable
private fun DPad(buttons: Int, onSet: (Int, Boolean) -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        HoldButton("▲", (buttons and GamepadButtons.UP) != 0, Modifier.size(48.dp)) { onSet(GamepadButtons.UP, it) }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            HoldButton("◄", (buttons and GamepadButtons.LEFT) != 0, Modifier.size(48.dp)) { onSet(GamepadButtons.LEFT, it) }
            Spacer(Modifier.size(40.dp))
            HoldButton("►", (buttons and GamepadButtons.RIGHT) != 0, Modifier.size(48.dp)) { onSet(GamepadButtons.RIGHT, it) }
        }
        HoldButton("▼", (buttons and GamepadButtons.DOWN) != 0, Modifier.size(48.dp)) { onSet(GamepadButtons.DOWN, it) }
    }
}

@Composable
private fun AbxyCluster(buttons: Int, onSet: (Int, Boolean) -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        RoundHoldButton("Y", Color(0xFFE3B341), (buttons and GamepadButtons.Y) != 0) { onSet(GamepadButtons.Y, it) }
        Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            RoundHoldButton("X", Color(0xFF4C9AFF), (buttons and GamepadButtons.X) != 0) { onSet(GamepadButtons.X, it) }
            RoundHoldButton("B", Color(0xFFEF5350), (buttons and GamepadButtons.B) != 0) { onSet(GamepadButtons.B, it) }
        }
        RoundHoldButton("A", Color(0xFF4CAF50), (buttons and GamepadButtons.A) != 0) { onSet(GamepadButtons.A, it) }
    }
}

@Composable
private fun RoundHoldButton(
    label: String,
    accent: Color,
    pressed: Boolean,
    onState: (Boolean) -> Unit
) {
    Box(
        modifier = Modifier
            .size(52.dp)
            .clip(CircleShape)
            .background(if (pressed) accent else accent.copy(alpha = 0.22f))
            .border(2.dp, accent.copy(alpha = 0.7f), CircleShape)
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
            color = if (pressed) Color.White else MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun HoldButton(
    label: String,
    pressed: Boolean,
    modifier: Modifier = Modifier,
    onState: (Boolean) -> Unit
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (pressed) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.surfaceContainerHigh
            )
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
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
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (pressed) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
        )
    }
}
