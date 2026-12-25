package com.airmouse.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.airmouse.data.AppPrefs
import com.airmouse.data.CustomWidget
import com.airmouse.input.parseKeyCombo
import com.airmouse.net.AirMouseClient
import kotlin.math.roundToInt

@Composable
fun CustomLayoutScreen(
    client: AirMouseClient,
    prefs: AppPrefs,
    hapticsEnabled: Boolean
) {
    val haptic = LocalHapticFeedback.current
    var widgets by remember { mutableStateOf(prefs.loadCustomWidgets()) }
    var editMode by remember { mutableStateOf(false) }
    var selectedId by remember { mutableStateOf<String?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }

    fun persist(next: List<CustomWidget>) {
        widgets = next
        prefs.saveCustomWidgets(next)
    }

    fun trigger(widget: CustomWidget) {
        if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        when (widget.kind) {
            "command" -> client.command(widget.actionValue)
            "key_combo" -> {
                val (mods, key) = parseKeyCombo(widget.actionValue)
                if (key.isNotEmpty()) client.keyTap(keyName = key, modifiers = mods.ifEmpty { null })
            }
            "text" -> client.typeText(widget.actionValue)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Toolbar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = editMode,
                onClick = { editMode = !editMode; if (!editMode) selectedId = null },
                label = { Text(if (editMode) "Done editing" else "Edit layout") },
                leadingIcon = {
                    Icon(if (editMode) Icons.Outlined.Check else Icons.Outlined.Edit, null, modifier = Modifier.size(18.dp))
                }
            )
            if (editMode) {
                AssistChip(
                    onClick = { showAddDialog = true },
                    label = { Text("Add") },
                    leadingIcon = { Icon(Icons.Outlined.Add, null, modifier = Modifier.size(18.dp)) }
                )
            }
            Spacer(Modifier.weight(1f))
            if (editMode && selectedId != null) {
                val sel = widgets.firstOrNull { it.id == selectedId }
                if (sel != null) {
                    IconButton(onClick = {
                        persist(widgets.map {
                            if (it.id == sel.id) it.copy(
                                widthFraction = (it.widthFraction + 0.06f).coerceAtMost(0.95f),
                                heightFraction = (it.heightFraction + 0.03f).coerceAtMost(0.55f)
                            ) else it
                        })
                    }) { Icon(Icons.Outlined.AddBox, "Grow widget") }
                    IconButton(onClick = {
                        persist(widgets.map {
                            if (it.id == sel.id) it.copy(
                                widthFraction = (it.widthFraction - 0.06f).coerceAtLeast(0.18f),
                                heightFraction = (it.heightFraction - 0.03f).coerceAtLeast(0.08f)
                            ) else it
                        })
                    }) { Icon(Icons.Outlined.IndeterminateCheckBox, "Shrink widget") }
                    IconButton(onClick = {
                        persist(widgets.filterNot { it.id == sel.id })
                        selectedId = null
                    }) { Icon(Icons.Outlined.DeleteOutline, "Delete widget", tint = MaterialTheme.colorScheme.error) }
                }
            }
        }

        // Interactive canvas
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .border(
                    width = if (editMode) 1.5.dp else 1.dp,
                    color = if (editMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    shape = RoundedCornerShape(24.dp)
                )
        ) {
            val density = LocalDensity.current
            val areaW = with(density) { maxWidth.toPx() }
            val areaH = with(density) { maxHeight.toPx() }

            if (widgets.isEmpty()) {
                Text(
                    "Tap 'Edit layout' → 'Add' to create your custom remote.",
                    modifier = Modifier.align(Alignment.Center).padding(24.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            widgets.forEach { widget ->
                val isSelected = editMode && selectedId == widget.id
                val wPx = (widget.widthFraction * areaW).coerceAtLeast(70f)
                val hPx = (widget.heightFraction * areaH).coerceAtLeast(44f)
                val xPx = (widget.xFraction * areaW).coerceIn(0f, (areaW - wPx).coerceAtLeast(0f))
                val yPx = (widget.yFraction * areaH).coerceIn(0f, (areaH - hPx).coerceAtLeast(0f))

                Box(
                    modifier = Modifier
                        .offset { IntOffset(xPx.roundToInt(), yPx.roundToInt()) }
                        .size(
                            width = with(density) { wPx.toDp() },
                            height = with(density) { hPx.toDp() }
                        )
                        .clip(RoundedCornerShape(18.dp))
                        .background(
                            if (isSelected) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceContainerHigh
                        )
                        .border(
                            width = if (isSelected) 2.dp else 1.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outlineVariant,
                            shape = RoundedCornerShape(18.dp)
                        )
                        .clickable {
                            if (editMode) selectedId = widget.id else trigger(widget)
                        }
                        .pointerInput(editMode, widget.id, areaW, areaH) {
                            if (!editMode) return@pointerInput
                            detectDragGestures(
                                onDragStart = { selectedId = widget.id },
                                onDrag = { change, drag ->
                                    change.consume()
                                    val updated = widgets.map {
                                        if (it.id == widget.id) {
                                            val nx = (it.xFraction + drag.x / areaW).coerceIn(0f, 1f - it.widthFraction)
                                            val ny = (it.yFraction + drag.y / areaH).coerceIn(0f, 1f - it.heightFraction)
                                            it.copy(xFraction = nx, yFraction = ny)
                                        } else it
                                    }
                                    widgets = updated
                                },
                                onDragEnd = { prefs.saveCustomWidgets(widgets) }
                            )
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(6.dp)) {
                        Text(
                            widget.label,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (editMode) {
                            Text(
                                widget.actionValue,
                                fontSize = 10.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddWidgetDialog(
            onDismiss = { showAddDialog = false },
            onAdd = { label, kind, action ->
                val newW = CustomWidget(
                    kind = kind,
                    label = label.trim().ifEmpty { action },
                    actionValue = action.trim(),
                    xFraction = 0.08f,
                    yFraction = 0.08f,
                    widthFraction = 0.36f,
                    heightFraction = 0.13f
                )
                persist(widgets + newW)
                selectedId = newW.id
                showAddDialog = false
            }
        )
    }
}

@Composable
private fun AddWidgetDialog(
    onDismiss: () -> Unit,
    onAdd: (label: String, kind: String, action: String) -> Unit
) {
    var label by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("key_combo") }
    var action by remember { mutableStateOf("ctrl+s") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add widget") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = kind == "key_combo", onClick = { kind = "key_combo"; action = "ctrl+s" }, label = { Text("Shortcut") })
                    FilterChip(selected = kind == "command", onClick = { kind = "command"; action = "play_pause" }, label = { Text("Media") })
                    FilterChip(selected = kind == "text", onClick = { kind = "text"; action = "Hello!" }, label = { Text("Text") })
                }
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text("Button label") },
                    singleLine = true
                )
                OutlinedTextField(
                    value = action,
                    onValueChange = { action = it },
                    label = {
                        Text(
                            when (kind) {
                                "command" -> "Command (e.g. mute, vol_up, next_slide)"
                                "text" -> "Text to type"
                                else -> "Keys (e.g. ctrl+shift+s, alt+f4)"
                            }
                        )
                    },
                    singleLine = true
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onAdd(label, kind, action) },
                enabled = action.isNotBlank()
            ) { Text("Add") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
