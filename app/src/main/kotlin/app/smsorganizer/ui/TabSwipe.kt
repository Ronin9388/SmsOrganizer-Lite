package app.smsorganizer.ui

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.abs

/**
 * Swiping sideways anywhere on the screen moves to the next or previous tab. In a right-to-left layout the tabs run the other way,
 * so the direction flips with it. A message row that has its own swipe action keeps that action: this only reacts where nothing else
 * takes the drag (empty space, headers, rows whose swipe is switched off).
 */
@Composable
fun Modifier.tabSwipe(onNext: () -> Unit, onPrevious: () -> Unit): Modifier {
    val next by rememberUpdatedState(onNext)
    val prev by rememberUpdatedState(onPrevious)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val threshold = with(LocalDensity.current) { 72.dp.toPx() }
    return pointerInput(rtl, threshold) {
        var total = 0f
        detectHorizontalDragGestures(
            onDragStart = { total = 0f },
            onDragEnd = {
                if (abs(total) > threshold) {
                    // Finger moving left shows what is to the right: the next tab in left-to-right, the previous one in right-to-left.
                    val fingerLeft = total < 0
                    if (fingerLeft != rtl) next() else prev()
                }
                total = 0f
            },
            onDragCancel = { total = 0f },
            onHorizontalDrag = { _, d -> total += d },
        )
    }
}
