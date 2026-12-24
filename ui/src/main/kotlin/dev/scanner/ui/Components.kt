package dev.scanner.ui

import android.graphics.Bitmap
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException

val Background = Color(0xFFF5F6F8)
val Ink = Color(0xFF151922)
val Muted = Color(0xFF646B79)
val Pale = Color(0xFFE7EDFF)
val Blue = Color(0xFF254DFF)
val Dark = Color(0xFF111318)
val Mint = Color(0xFF95FFD5)
val Shape = RoundedCornerShape(20.dp)

@Composable
fun Symbol(@DrawableRes id: Int, label: String? = null, color: Color = LocalContentColor.current) =
    Icon(painterResource(id), label, Modifier.size(24.dp), tint = color)

@Composable
fun Action(@DrawableRes id: Int, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick, enabled = enabled) { Symbol(id, label) }
}

@Composable
fun Primary(text: String, icon: Int, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Button(
        onClick,
        modifier.height(60.dp),
        shape = Shape,
        contentPadding = PaddingValues(horizontal = 10.dp),
    ) {
        Symbol(icon)
        Spacer(Modifier.width(10.dp))
        Text(text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun Header(title: String, back: () -> Unit, right: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 10.dp).heightIn(min = 60.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Action(R.drawable.ic_back, stringResource(R.string.back), onClick = back)
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            Text(title, fontSize = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        right()
    }
}

@Composable
fun Counter(index: Int, size: Int, select: (Int) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Action(R.drawable.ic_prev, stringResource(R.string.previous), index > 0) {
            select(index - 1)
        }
        Text(stringResource(R.string.counter, index + 1, size), fontSize = 14.sp)
        Action(R.drawable.ic_next, stringResource(R.string.next), index + 1 < size) {
            select(index + 1)
        }
    }
}

@Composable
fun Confirm(title: String, body: String, dismiss: () -> Unit, accept: () -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(title) },
        text = { Text(body) },
        confirmButton = {
            TextButton(accept) {
                Text(stringResource(R.string.delete), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(dismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
fun <T : Any> Loading(key: Any, request: suspend () -> T, content: @Composable (T) -> Unit) {
    key(key) {
        var result by remember { mutableStateOf<T?>(null) }
        var failed by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            try {
                result = request()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed = true
            }
        }
        val value = result
        when {
            value != null -> content(value)
            failed -> Text(stringResource(R.string.preview_error), fontSize = 12.sp)
            else -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
        }
    }
}

@Composable
fun Thumbnail(key: Any, request: suspend () -> Bitmap) {
    Loading(key, request) { Image(it.asImageBitmap(), null, Modifier.fillMaxSize()) }
}
