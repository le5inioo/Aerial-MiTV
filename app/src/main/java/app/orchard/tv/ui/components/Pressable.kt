package app.orchard.tv.ui.components

import android.os.Handler
import android.os.Looper
import android.view.KeyEvent as NativeKeyEvent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import app.orchard.tv.system.Sounds
import app.orchard.tv.ui.theme.LocalReducedMotion
import app.orchard.tv.ui.theme.Motion

/** How long a press must hold before it becomes a long press (owner, 2026-12-22). */
private const val LONG_PRESS_MS = 700L

fun KeyEvent.isSelect(): Boolean = when (nativeKeyEvent.keyCode) {
    NativeKeyEvent.KEYCODE_DPAD_CENTER, NativeKeyEvent.KEYCODE_ENTER, NativeKeyEvent.KEYCODE_NUMPAD_ENTER,
    NativeKeyEvent.KEYCODE_BUTTON_A, NativeKeyEvent.KEYCODE_BUTTON_SELECT -> true
    else -> false
}

class PressState {
    var focused by mutableStateOf(false)
    var pressed by mutableStateOf(false)

    /** The press under way came from the remote; a finger on the control must not end it. */
    internal var byKey = false
}

/**
 * Takes taps that land on an overlay's panel, so they neither fall through to Home nor reach a
 * scrim around the panel that closes it.
 */
fun Modifier.consumeTaps(): Modifier = pointerInput(Unit) { detectTapGestures { } }

/**
 * A tap here closes the overlay. Add it only while the overlay is up: an idle pointer handler
 * still takes every touch from Home beneath it.
 */
fun Modifier.dismissOnTap(onDismiss: () -> Unit): Modifier = pointerInput(Unit) { detectTapGestures { onDismiss() } }

/**
 * A focusable control for the remote. It fires on key up, and only for a press that began on it:
 * when a long press opens a menu, the key-up that ends that press must not also choose the menu's
 * first item.
 *
 * A tap (touch screen or mouse, issue #60) does the same: it focuses the control and fires when the
 * finger lifts. Touches already go only to the control they began on, and a drag that turns into a
 * scroll cancels the tap.
 */
@Composable
fun Pressable(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    focusRequester: FocusRequester? = null,
    focusedScale: Float = 1.06f,
    onKey: ((KeyEvent) -> Boolean)? = null,
    /** Optional long press; while it is held the normal click is suppressed on key up. */
    onLongClick: (() -> Unit)? = null,
    content: @Composable BoxScope.(PressState) -> Unit,
) {
    val state = remember { PressState() }
    val ownRequester = remember { FocusRequester() }
    val requester = focusRequester ?: ownRequester
    val click by rememberUpdatedState(onClick)
    val longClick by rememberUpdatedState(onLongClick)
    val handler = remember { Handler(Looper.getMainLooper()) }
    // A long press that already fired: the key-up that follows must not also be a click.
    val longFired = remember { mutableStateOf(false) }
    val hold = remember {
        Runnable {
            // Both the timer (remote) and the gesture (touch) can call this; fire once.
            if (longFired.value) return@Runnable
            if (longClick != null) {
                longFired.value = true
                longClick?.invoke()
            }
        }
    }
    DisposableEffect(Unit) { onDispose { handler.removeCallbacks(hold) } }
    val reduced = LocalReducedMotion.current
    val targetScale = when {
        reduced -> 1f
        state.pressed -> focusedScale - 0.05f
        state.focused -> focusedScale
        else -> 1f
    }
    val scaleState = animateFloatAsState(
        targetValue = targetScale,
        animationSpec = if (state.pressed) tween(100, easing = Motion.EaseOut) else spring(dampingRatio = 1f, stiffness = 520f),
        label = "pressable-scale",
    )
    // A resting control adds no render layer at all: only bool flips recompose here, while every
    // frame of the scale animation is read inside the layer's draw lambda.
    val scaling by remember { derivedStateOf { scaleState.value != 1f } }
    val transform = if (scaling || targetScale != 1f) Modifier.graphicsLayer {
        scaleX = scaleState.value
        scaleY = scaleState.value
    } else Modifier
    Box(
        modifier
            .focusRequester(requester)
            .onFocusChanged {
                if (it.isFocused && !state.focused) Sounds.focusMoved()
                state.focused = it.isFocused
                if (!it.isFocused) {
                    state.pressed = false
                    state.byKey = false
                }
            }
            .pointerInput(enabled, longClick) {
                if (!enabled) return@pointerInput
                longFired.value = false
                if (longClick != null) {
                    // With a long-press callback, a held finger fires onLongPress instead of onTap.
                    detectTapGestures(
                        onPress = {
                            state.pressed = true
                            handler.removeCallbacks(hold)
                            handler.postDelayed(hold, LONG_PRESS_MS)
                            tryAwaitRelease()
                            handler.removeCallbacks(hold)
                            if (!state.byKey) state.pressed = false
                        },
                        onLongPress = { hold.run() },
                        onTap = {
                            runCatching { requester.requestFocus() }
                            if (longFired.value) { longFired.value = false; return@detectTapGestures }
                            Sounds.select()
                            click()
                        },
                    )
                } else {
                    detectTapGestures(
                        onPress = {
                            state.pressed = true
                            tryAwaitRelease()
                            if (!state.byKey) state.pressed = false
                        },
                        onTap = {
                            runCatching { requester.requestFocus() }
                            Sounds.select()
                            click()
                        },
                    )
                }
            }
            .onKeyEvent { e ->
                if (onKey?.invoke(e) == true) return@onKeyEvent true
                if (!e.isSelect()) return@onKeyEvent false
                when (e.type) {
                    KeyEventType.KeyDown -> {
                        if (e.nativeKeyEvent.repeatCount == 0) {
                            state.pressed = true
                            state.byKey = true
                            longFired.value = false
                            if (longClick != null) handler.postDelayed(hold, LONG_PRESS_MS)
                        }
                        true
                    }
                    KeyEventType.KeyUp -> {
                        handler.removeCallbacks(hold)
                        val fired = longFired.value
                        longFired.value = false
                        val was = state.pressed && state.byKey
                        state.pressed = false
                        state.byKey = false
                        // A long press already acted; its key-up is not a click (no ban).
                        if (was && !fired) {
                            Sounds.select()
                            onClick()
                        }
                        true
                    }
                    else -> false
                }
            }
            .focusable(enabled)
            // After the focusable: the bounds a scroll container brings into view are then the
            // card's own, not the 8% larger ones of the focus animation, which made a sheet or
            // list shift a few pixels with every move of focus and settle back.
            .then(transform),
    ) { content(state) }
}
