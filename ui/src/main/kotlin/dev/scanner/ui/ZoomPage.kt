package dev.scanner.ui

import android.graphics.Bitmap
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.abs

@Composable
fun ZoomPage(image: Bitmap, index: Int, pageCount: Int, select: (Int) -> Unit) {
    val onSelect by rememberUpdatedState(select)
    key(image, index) {
        val view = remember { PageTransform() }
        val slide by
            animateFloatAsState(
                view.drag,
                animationSpec = if (view.drag == 0f) spring() else snap(),
                label = "Page drag",
            )
        Box(
            Modifier.fillMaxSize()
                .clipToBounds()
                .pointerInput(Unit) { detectTapGestures(onDoubleTap = { view.toggleZoom() }) }
                .pointerInput(pageCount) {
                    awaitEachGesture {
                        val target = trackPageGesture(view, index, pageCount)
                        view.drag = 0f
                        if (target != null) onSelect(target)
                    }
                }
                .padding(24.dp, 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                image.asImageBitmap(),
                stringResource(R.string.scan_page),
                Modifier.graphicsLayer {
                        scaleX = view.scale
                        scaleY = view.scale
                        translationX = view.pan.x + slide
                        translationY = view.pan.y
                    }
                    .aspectRatio(image.width.toFloat() / image.height)
                    .shadow(8.dp)
                    .background(Color.White),
                contentScale = ContentScale.Fit,
            )
        }
    }
}

private class PageTransform {
    var scale by mutableFloatStateOf(1f)
        private set

    var pan by mutableStateOf(Offset.Zero)
        private set

    var drag by mutableFloatStateOf(0f)

    fun toggleZoom() {
        scale = if (scale > 1f) 1f else 2.5f
        pan = Offset.Zero
    }

    fun move(size: IntSize, delta: Offset, zoom: Float) {
        scale = (scale * zoom).coerceIn(1f, 5f)
        val dx = size.width * (scale - 1) / 2
        val dy = size.height * (scale - 1) / 2
        pan = Offset((pan.x + delta.x).coerceIn(-dx, dx), (pan.y + delta.y).coerceIn(-dy, dy))
    }
}

/** A page turn requires a horizontal, single-finger gesture from start to release at fit scale. */
private suspend fun AwaitPointerEventScope.trackPageGesture(
    view: PageTransform,
    index: Int,
    pageCount: Int,
): Int? {
    awaitFirstDown(requireUnconsumed = false)
    var paging = view.scale == 1f && pageCount > 1
    var movement = Offset.Zero
    var dragging = false
    while (true) {
        val event = awaitPointerEvent()
        val changes = event.changes
        if (changes.any { it.isConsumed }) return null
        // Never reinterpret the end of a pinch as a swipe, even after returning to 1x.
        if (changes.size > 1) {
            paging = false
            view.drag = 0f
        }
        if (changes.none { it.pressed }) break
        val delta = event.calculatePan()
        val zoom = event.calculateZoom()
        movement += delta
        if (!dragging && zoom == 1f && movement.getDistance() <= viewConfiguration.touchSlop)
            continue
        dragging = true
        if (paging) {
            if (abs(movement.y) >= abs(movement.x) && abs(movement.y) > viewConfiguration.touchSlop)
                return null
            val canTurn = if (movement.x < 0) index < pageCount - 1 else index > 0
            view.drag = movement.x * if (canTurn) .65f else .12f
        } else {
            view.move(size, delta, zoom)
        }
        changes.forEach { it.consume() }
    }
    val threshold = minOf(72.dp.toPx(), size.width * .2f)
    if (!paging || abs(movement.x) < threshold) return null
    val target = index + if (movement.x < 0) 1 else -1
    return target.takeIf { it in 0 until pageCount }
}
