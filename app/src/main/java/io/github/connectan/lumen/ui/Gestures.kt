package io.github.connectan.lumen.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput

/**
 * Tap / long-press for an icon. The down event is consumed so the page behind does not
 * also see a long press; moves are left alone so the pager and the drawer swipe still work.
 * After a long press the finger is tracked by the root drag observer, not here — the icon
 * may leave the composition mid-drag (page change, drawer closing).
 */
@Composable
fun Modifier.iconGestures(onTap: () -> Unit, onLongPress: (Offset) -> Unit): Modifier {
    val tap = rememberUpdatedState(onTap)
    val longPress = rememberUpdatedState(onLongPress)
    return pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown()
            down.consume()
            var released = false
            val timedOut = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (true) {
                    val ev = awaitPointerEvent()
                    val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!ch.pressed) {
                        released = true
                        ch.consume()
                        break
                    }
                    if (ch.isConsumed || (ch.position - down.position).getDistance() > viewConfiguration.touchSlop) break
                }
                false
            } == null
            when {
                timedOut -> {
                    longPress.value(down.position)
                    do {
                        val ev = awaitPointerEvent()
                    } while (ev.changes.any { it.pressed })
                }
                released -> tap.value()
            }
        }
    }
}

/**
 * Root-level observer for drags that started with a long press. It looks at events in the
 * Initial pass (before any child), and once a drag is active it consumes them, so the pager
 * and lists underneath stay still.
 */
fun Modifier.dragObserver(state: LauncherState): Modifier = pointerInput(state) {
    awaitPointerEventScope {
        while (true) {
            val ev = awaitPointerEvent(PointerEventPass.Initial)
            val d = state.drag
            if (!d.armed && !d.active) continue
            val ch = ev.changes.firstOrNull() ?: continue
            if (!d.active) {
                if (!ch.pressed) {
                    state.cancelArm(); continue
                }
                if ((ch.position - d.startPos).getDistance() > viewConfiguration.touchSlop * 1.5f) state.beginDrag() else continue
            }
            if (ch.pressed) {
                state.dragTo(ch.position)
                ch.consume()
            } else {
                ch.consume()
                state.endDrag()
            }
        }
    }
}
