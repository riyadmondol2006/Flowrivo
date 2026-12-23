package com.riyadm.flowrivo.screens

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventTimeoutCancellationException
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics

/** Buttons only know taps. This lets one be held as well: it looks at the finger first, and once it counts as a hold the button never sees it lift, so no tap follows. */
internal fun Modifier.holdable(held: () -> Unit): Modifier = semantics { onLongClick { held(); true } }.pointerInput(Unit) {
    awaitEachGesture {
        awaitFirstDown(false, PointerEventPass.Initial)
        val long = try { withTimeout(viewConfiguration.longPressTimeoutMillis) { waitForUpOrCancellation(PointerEventPass.Initial) }; false } catch (e: PointerEventTimeoutCancellationException) { true }
        if (long) { held(); do { val e = awaitPointerEvent(PointerEventPass.Initial); e.changes.forEach { it.consume() } } while (e.changes.any { it.pressed }) }
    }
}
