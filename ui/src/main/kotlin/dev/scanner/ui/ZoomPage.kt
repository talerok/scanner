package dev.scanner.ui

import android.graphics.Bitmap
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*

@Composable
fun ZoomPage(image: Bitmap) {
    var scale by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier.fillMaxSize()
            .clipToBounds()
            .pointerInput(Unit) {
                detectTapGestures(
                    onDoubleTap = {
                        scale = if (scale > 1f) 1f else 2.5f
                        pan = Offset.Zero
                    }
                )
            }
            .pointerInput(Unit) {
                detectTransformGestures { _, move, zoom, _ ->
                    scale = (scale * zoom).coerceIn(1f, 5f)
                    val dx = size.width * (scale - 1) / 2
                    val dy = size.height * (scale - 1) / 2
                    pan =
                        Offset(
                            (pan.x + move.x).coerceIn(-dx, dx),
                            (pan.y + move.y).coerceIn(-dy, dy),
                        )
                }
            }
            .padding(24.dp, 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            image.asImageBitmap(),
            stringResource(R.string.scan_page),
            Modifier.graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = pan.x
                    translationY = pan.y
                }
                .aspectRatio(image.width.toFloat() / image.height)
                .shadow(8.dp)
                .background(Color.White),
            contentScale = ContentScale.Fit,
        )
    }
}
