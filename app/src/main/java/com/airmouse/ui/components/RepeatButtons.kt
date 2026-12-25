package com.airmouse.ui.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Reusable hold-to-repeat surface: fires [onStep] immediately on press, pauses
 * [initialDelayMs], then repeats every [repeatIntervalMs] until finger lifts or cancels.
 */
@Composable
fun RepeatHoldSurface(
    onStep: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = CircleShape,
    containerColor: Color = MaterialTheme.colorScheme.secondaryContainer,
    pressedColor: Color = MaterialTheme.colorScheme.primary,
    contentColor: Color = MaterialTheme.colorScheme.onSecondaryContainer,
    pressedContentColor: Color = MaterialTheme.colorScheme.onPrimary,
    initialDelayMs: Long = 320L,
    repeatIntervalMs: Long = 75L,
    content: @Composable BoxScope.() -> Unit
) {
    val currentOnStep by rememberUpdatedState(onStep)
    val scope = rememberCoroutineScope()
    var pressed by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier.pointerInput(initialDelayMs, repeatIntervalMs) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                down.consume()
                pressed = true
                val repeatJob = scope.launch {
                    currentOnStep()
                    delay(initialDelayMs)
                    while (isActive) {
                        currentOnStep()
                        delay(repeatIntervalMs)
                    }
                }
                try {
                    do {
                        val event = awaitPointerEvent()
                        val ch = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) break
                        ch.consume()
                    } while (true)
                } finally {
                    repeatJob.cancel()
                    pressed = false
                }
            }
        },
        shape = shape,
        color = if (pressed) pressedColor else containerColor
    ) {
        CompositionLocalProvider(
            LocalContentColor provides if (pressed) pressedContentColor else contentColor
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
                content = content
            )
        }
    }
}
