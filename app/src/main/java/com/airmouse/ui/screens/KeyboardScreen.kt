package com.airmouse.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.airmouse.input.WinVk
import com.airmouse.net.AirMouseClient
import com.airmouse.ui.components.RepeatHoldSurface

@Composable
fun KeyboardScreen(
    client: AirMouseClient,
    hapticsEnabled: Boolean
) {
    val haptic = LocalHapticFeedback.current
    var unicodeText by remember { mutableStateOf("") }
    var ctrlOn by remember { mutableStateOf(false) }
    var altOn by remember { mutableStateOf(false) }
    var shiftOn by remember { mutableStateOf(false) }
    var metaOn by remember { mutableStateOf(false) }
    var fnOn by remember { mutableStateOf(false) }
    var altTabHolding by remember { mutableStateOf(false) }

    // Always release held Alt if user navigates away from Keyboard
    DisposableEffect(Unit) {
        onDispose {
            if (altTabHolding) {
                client.keyState(keyCode = WinVk.ALT, down = false)
            }
        }
    }

    fun pulse() {
        if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
    }

    fun startAltTabHold() {
        pulse()
        if (!altTabHolding) {
            altTabHolding = true
            client.keyState(keyCode = WinVk.ALT, down = true)
            client.keyTap(keyName = "tab")
        } else {
            client.keyTap(keyName = "tab")
        }
    }

    fun commitAltTab() {
        pulse()
        if (altTabHolding) {
            altTabHolding = false
            client.keyState(keyCode = WinVk.ALT, down = false)
        }
    }

    fun cancelAltTab() {
        pulse()
        if (altTabHolding) {
            altTabHolding = false
            client.keyTap(keyName = "escape")
            client.keyState(keyCode = WinVk.ALT, down = false)
        }
    }

    fun activeMods(): List<Int> = buildList {
        if (ctrlOn) add(WinVk.CTRL)
        if (altOn) add(WinVk.ALT)
        if (shiftOn) add(WinVk.SHIFT)
        if (metaOn) add(WinVk.META)
    }

    fun clearModifiers() {
        ctrlOn = false
        altOn = false
        shiftOn = false
        metaOn = false
    }

    fun tapKey(keyName: String) {
        pulse()
        if (altTabHolding) {
            // Allow arrow keys to navigate inside Windows Alt+Tab overlay
            client.keyTap(keyName = keyName)
            return
        }
        val mods = activeMods()
        client.keyTap(keyName = keyName, modifiers = mods.ifEmpty { null })
        if (mods.isNotEmpty()) clearModifiers()
    }

    fun tapCombo(mods: List<Int>, key: String) {
        pulse()
        client.keyTap(keyName = key, modifiers = mods)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Unicode text input bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = unicodeText,
                onValueChange = { unicodeText = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                shape = RoundedCornerShape(24.dp),
                placeholder = { Text("Type any Unicode text or emoji…") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = {
                    if (unicodeText.isNotEmpty()) {
                        pulse()
                        client.typeText(unicodeText)
                        unicodeText = ""
                    }
                })
            )
            FilledIconButton(
                onClick = {
                    if (unicodeText.isNotEmpty()) {
                        pulse()
                        client.typeText(unicodeText)
                        unicodeText = ""
                    }
                },
                modifier = Modifier.size(50.dp)
            ) {
                Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = "Send text")
            }
        }

        // Dedicated Alt+Tab Hold-to-Switch Control Card (easy thumb reach!)
        AnimatedVisibility(visible = altTabHolding) {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RepeatHoldSurface(
                        onStep = {
                            pulse()
                            client.keyTap(keyName = "tab", modifiers = listOf(WinVk.SHIFT))
                        },
                        modifier = Modifier.weight(1f).height(44.dp),
                        shape = RoundedCornerShape(14.dp),
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        initialDelayMs = 300L,
                        repeatIntervalMs = 220L
                    ) { Text("← Prev", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }

                    RepeatHoldSurface(
                        onStep = {
                            pulse()
                            client.keyTap(keyName = "tab")
                        },
                        modifier = Modifier.weight(1f).height(44.dp),
                        shape = RoundedCornerShape(14.dp),
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        initialDelayMs = 300L,
                        repeatIntervalMs = 220L
                    ) { Text("Tab →", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }

                    Button(
                        onClick = ::commitAltTab,
                        modifier = Modifier.weight(1f).height(44.dp),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(0.dp)
                    ) { Text("Open", fontSize = 13.sp, maxLines = 1) }

                    OutlinedButton(
                        onClick = ::cancelAltTab,
                        modifier = Modifier.height(44.dp),
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                    ) { Text("Esc", fontSize = 12.sp, maxLines = 1) }
                }
            }
        }

        // Quick shortcut chips (with hold-mode Alt+Tab!)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = altTabHolding,
                onClick = { if (altTabHolding) commitAltTab() else startAltTabHold() },
                label = { Text(if (altTabHolding) "Alt+Tab (Held)" else "Alt+Tab", maxLines = 1) },
                leadingIcon = {
                    Icon(Icons.Outlined.SwapHoriz, null, modifier = Modifier.size(16.dp))
                }
            )
            AssistChip(onClick = { tapCombo(listOf(WinVk.CTRL), "c") }, label = { Text("Ctrl+C", maxLines = 1) })
            AssistChip(onClick = { tapCombo(listOf(WinVk.CTRL), "v") }, label = { Text("Ctrl+V", maxLines = 1) })
            AssistChip(onClick = { tapCombo(listOf(WinVk.CTRL), "z") }, label = { Text("Ctrl+Z", maxLines = 1) })
            AssistChip(onClick = { tapCombo(listOf(WinVk.CTRL), "a") }, label = { Text("Ctrl+A", maxLines = 1) })
            AssistChip(onClick = { tapCombo(listOf(WinVk.META), "d") }, label = { Text("Win+D", maxLines = 1) })
            AssistChip(onClick = { tapCombo(listOf(WinVk.CTRL, WinVk.SHIFT), "escape") }, label = { Text("TaskMgr", maxLines = 1) })
        }

        // Sticky modifiers + local Fn layer toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ModToggleKey("Fn", fnOn, Modifier.weight(1f)) { pulse(); fnOn = !fnOn }
            ModToggleKey("Ctrl", ctrlOn, Modifier.weight(1f)) { pulse(); ctrlOn = !ctrlOn }
            ModToggleKey("Alt", altOn, Modifier.weight(1f)) { pulse(); altOn = !altOn }
            ModToggleKey("Shift", shiftOn, Modifier.weight(1f)) { pulse(); shiftOn = !shiftOn }
            ModToggleKey("Win", metaOn, Modifier.weight(1f)) { pulse(); metaOn = !metaOn }
        }

        // Top row: F1-F12 when Fn is ON, or numbers + Esc/Del when Fn is OFF
        if (fnOn) {
            KeyRow(
                keys = listOf("F1" to "f1", "F2" to "f2", "F3" to "f3", "F4" to "f4", "F5" to "f5", "F6" to "f6"),
                onKey = ::tapKey
            )
            KeyRow(
                keys = listOf("F7" to "f7", "F8" to "f8", "F9" to "f9", "F10" to "f10", "F11" to "f11", "F12" to "f12"),
                onKey = ::tapKey
            )
            KeyRow(
                keys = listOf("PrtSc" to "printscreen", "Ins" to "insert", "Home" to "home", "End" to "end", "PgUp" to "pageup", "PgDn" to "pagedown"),
                onKey = ::tapKey
            )
        } else {
            KeyRow(
                keys = listOf("Esc" to "escape", "1" to "1", "2" to "2", "3" to "3", "4" to "4", "5" to "5", "6" to "6", "7" to "7", "8" to "8", "9" to "9", "0" to "0"),
                onKey = ::tapKey
            )
            KeyRow(
                keys = listOf("q", "w", "e", "r", "t", "y", "u", "i", "o", "p").map { (if (shiftOn) it.uppercase() else it) to it },
                onKey = ::tapKey
            )
            KeyRow(
                keys = listOf("a", "s", "d", "f", "g", "h", "j", "k", "l").map { (if (shiftOn) it.uppercase() else it) to it },
                onKey = ::tapKey
            )
            KeyRow(
                keys = listOf("z", "x", "c", "v", "b", "n", "m").map { (if (shiftOn) it.uppercase() else it) to it } + listOf("." to ".", "/" to "/"),
                onKey = ::tapKey
            )
        }

        // Action row: Tab, Space, Backspace, Delete, Enter
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FilledTonalButton(
                onClick = { tapKey("tab") },
                modifier = Modifier.weight(0.9f).fillMaxHeight(),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(0.dp)
            ) { Text("Tab", fontSize = 13.sp, maxLines = 1) }

            RepeatHoldSurface(
                onStep = { tapKey("space") },
                modifier = Modifier.weight(1.9f).fillMaxHeight(),
                shape = RoundedCornerShape(14.dp),
                initialDelayMs = 350L,
                repeatIntervalMs = 65L
            ) { Text("Space", fontSize = 13.sp, maxLines = 1) }

            RepeatHoldSurface(
                onStep = { tapKey("backspace") },
                modifier = Modifier.weight(0.9f).fillMaxHeight(),
                shape = RoundedCornerShape(14.dp),
                initialDelayMs = 300L,
                repeatIntervalMs = 60L
            ) { Icon(Icons.AutoMirrored.Outlined.Backspace, contentDescription = "Backspace", modifier = Modifier.size(18.dp)) }

            RepeatHoldSurface(
                onStep = { tapKey("delete") },
                modifier = Modifier.weight(0.8f).fillMaxHeight(),
                shape = RoundedCornerShape(14.dp),
                initialDelayMs = 300L,
                repeatIntervalMs = 60L
            ) { Text("Del", fontSize = 13.sp, maxLines = 1) }

            Button(
                onClick = { if (altTabHolding) commitAltTab() else tapKey("enter") },
                modifier = Modifier.weight(1.1f).fillMaxHeight(),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(0.dp)
            ) { Text(if (altTabHolding) "Pick" else "Enter", fontSize = 13.sp, maxLines = 1) }
        }

        // Arrow keys cluster (hold-to-repeat)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                RepeatHoldSurface(
                    onStep = { tapKey("up") },
                    modifier = Modifier.size(width = 68.dp, height = 46.dp),
                    shape = RoundedCornerShape(14.dp),
                    initialDelayMs = 280L,
                    repeatIntervalMs = 70L
                ) { Icon(Icons.Outlined.KeyboardArrowUp, contentDescription = "Up") }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    RepeatHoldSurface(
                        onStep = { tapKey("left") },
                        modifier = Modifier.size(width = 68.dp, height = 46.dp),
                        shape = RoundedCornerShape(14.dp),
                        initialDelayMs = 280L,
                        repeatIntervalMs = 70L
                    ) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, contentDescription = "Left") }

                    RepeatHoldSurface(
                        onStep = { tapKey("down") },
                        modifier = Modifier.size(width = 68.dp, height = 46.dp),
                        shape = RoundedCornerShape(14.dp),
                        initialDelayMs = 280L,
                        repeatIntervalMs = 70L
                    ) { Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = "Down") }

                    RepeatHoldSurface(
                        onStep = { tapKey("right") },
                        modifier = Modifier.size(width = 68.dp, height = 46.dp),
                        shape = RoundedCornerShape(14.dp),
                        initialDelayMs = 280L,
                        repeatIntervalMs = 70L
                    ) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = "Right") }
                }
            }
        }
    }
}

@Composable
private fun ModToggleKey(
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val colors = if (active) {
        ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.primary,
            contentColor = MaterialTheme.colorScheme.onPrimary
        )
    } else {
        ButtonDefaults.filledTonalButtonColors()
    }
    Button(
        onClick = onClick,
        modifier = modifier.height(44.dp),
        shape = RoundedCornerShape(14.dp),
        colors = colors,
        contentPadding = PaddingValues(0.dp)
    ) {
        Text(label, fontSize = 13.sp, maxLines = 1, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
    }
}

@Composable
private fun KeyRow(
    keys: List<Pair<String, String>>,
    onKey: (String) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        keys.forEach { (label, code) ->
            Surface(
                onClick = { onKey(code) },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(label, fontSize = if (label.length > 2) 11.sp else 14.sp, maxLines = 1)
                }
            }
        }
    }
}
