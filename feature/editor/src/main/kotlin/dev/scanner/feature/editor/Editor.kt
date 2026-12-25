package dev.scanner.feature.editor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import dev.scanner.api.CropSource
import dev.scanner.core.*
import dev.scanner.ui.*
import dev.scanner.ui.R
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

private enum class Panel {
    DELETE,
    ADD,
    FILTER,
    SAVE,
    ORDER,
}

@Composable
fun Editor(
    state: EditorState,
    onAction: (EditorAction) -> Unit,
    camera: () -> Unit,
    gallery: () -> Unit,
    back: () -> Unit,
) {
    val draft = state.draft
    val page = draft.current ?: return
    val select: (Int) -> Unit = { onAction(EditorAction.Select(it)) }
    var panel by rememberSaveable { mutableStateOf<Panel?>(null) }
    val close = { panel = null }
    BackHandler { if (panel != null) close() else back() }
    state.original?.let { source ->
        val cancel = { onAction(EditorAction.CloseCrop) }
        BackHandler(onBack = cancel)
        CropEditor(source, page.crop, cancel) { onAction(EditorAction.SetCrop(it)) }
        return
    }
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Header(stringResource(R.string.review), back) {
            Action(R.drawable.ic_delete, stringResource(R.string.delete_page)) {
                panel = Panel.DELETE
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            when {
                state.preview != null ->
                    ZoomPage(state.preview, draft.index, draft.pages.size, select)
                state.previewFailed -> Text(stringResource(R.string.preview_error))
                else ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        if (page.filter == Filter.SHADOW)
                            Text(
                                stringResource(R.string.shadow_progress),
                                Modifier.padding(top = 12.dp),
                                color = Muted,
                                fontSize = 14.sp,
                            )
                    }
            }
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Counter(draft.index, draft.pages.size, select)
            if (draft.pages.size > 1)
                Box(Modifier.align(Alignment.CenterEnd).padding(end = 10.dp)) {
                    Action(R.drawable.ic_list, stringResource(R.string.order)) {
                        panel = Panel.ORDER
                    }
                }
        }
        Row(
            Modifier.widthIn(max = 540.dp)
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp)
        ) {
            Tool(stringResource(R.string.crop), R.drawable.ic_crop) {
                onAction(EditorAction.OpenCrop)
            }
            Tool(stringResource(R.string.rotate), R.drawable.ic_rotate) {
                onAction(EditorAction.Rotate)
            }
            Tool(stringResource(R.string.filter), R.drawable.ic_filter) { panel = Panel.FILTER }
            Tool(stringResource(R.string.add), R.drawable.ic_add) { panel = Panel.ADD }
        }
        Primary(
            stringResource(R.string.save_pdf),
            R.drawable.ic_save,
            Modifier.widthIn(max = 540.dp).fillMaxWidth().padding(20.dp, 14.dp),
        ) {
            panel = Panel.SAVE
        }
    }
    when (panel) {
        Panel.DELETE ->
            Confirm(
                stringResource(R.string.confirm_page),
                stringResource(R.string.delete_page_body),
                close,
            ) {
                close()
                onAction(EditorAction.Remove)
            }
        Panel.ADD ->
            Options(stringResource(R.string.add_pages), close) {
                Option(stringResource(R.string.capture), R.drawable.ic_camera) {
                    close()
                    camera()
                }
                Option(stringResource(R.string.from_gallery), R.drawable.ic_photo) {
                    close()
                    gallery()
                }
            }
        Panel.FILTER ->
            Options(stringResource(R.string.filter), close) {
                for ((filter, title) in
                    listOf(
                        Filter.ORIGINAL to stringResource(R.string.no_filter),
                        Filter.PAPER to stringResource(R.string.paper),
                        Filter.SHADOW to stringResource(R.string.shadow),
                        Filter.MONO to stringResource(R.string.mono),
                    )) {
                    Option(
                        title,
                        if (page.filter == filter) R.drawable.ic_check else R.drawable.ic_filter,
                        if (filter == Filter.SHADOW) stringResource(R.string.shadow_hint) else null,
                    ) {
                        close()
                        onAction(EditorAction.SetFilter(filter))
                    }
                }
            }
        Panel.ORDER ->
            Options(stringResource(R.string.move), close) {
                if (draft.index > 0)
                    Option(stringResource(R.string.earlier), R.drawable.ic_prev) {
                        close()
                        onAction(EditorAction.Move(draft.index - 1))
                    }
                if (draft.index < draft.pages.lastIndex)
                    Option(stringResource(R.string.later), R.drawable.ic_next) {
                        close()
                        onAction(EditorAction.Move(draft.index + 1))
                    }
            }
        Panel.SAVE -> {
            val defaultName =
                stringResource(
                    R.string.scan_name,
                    LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH-mm")),
                )
            var name by rememberSaveable { mutableStateOf(defaultName) }
            AlertDialog(
                onDismissRequest = close,
                title = { Text(stringResource(R.string.pdf_name)) },
                text = {
                    OutlinedTextField(
                        name,
                        { input ->
                            name =
                                input
                                    .filterNot { it == '/' || it == '\\' || it.isISOControl() }
                                    .take(90)
                        },
                        singleLine = true,
                    )
                },
                confirmButton = {
                    TextButton(
                        {
                            close()
                            onAction(EditorAction.Save(name.trim()))
                        },
                        enabled = name.trim().removeSuffix(".pdf").isNotBlank(),
                    ) {
                        Text(stringResource(R.string.save))
                    }
                },
                dismissButton = { TextButton(close) { Text(stringResource(R.string.cancel)) } },
            )
        }
        else -> Unit
    }
}

@Composable
private fun Options(title: String, close: () -> Unit, body: @Composable ColumnScope.() -> Unit) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text(title) },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), content = body) },
        confirmButton = { TextButton(close) { Text(stringResource(R.string.close)) } },
    )
}

@Composable
private fun Option(label: String, icon: Int, detail: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Symbol(icon, color = Blue)
        Spacer(Modifier.width(14.dp))
        Column {
            Text(label, fontSize = 16.sp)
            if (detail != null) Text(detail, color = Muted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun RowScope.Tool(label: String, icon: Int, onClick: () -> Unit) {
    Column(
        Modifier.weight(1f)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Symbol(icon)
        Text(
            label,
            Modifier.padding(top = 7.dp),
            textAlign = TextAlign.Center,
            fontSize = 13.sp,
            lineHeight = 16.sp,
        )
    }
}

@Composable
private fun CropEditor(
    source: CropSource,
    initial: Crop,
    close: () -> Unit,
    apply: (Crop) -> Unit,
) {
    var crop by remember { mutableStateOf(initial) }
    val photo = source.image
    val preserve = crop == Crop.Auto || (crop as? Crop.Manual)?.preserveCurves == true
    val mesh = source.auto.takeIf { preserve }
    val quad = (crop as? Crop.Manual)?.quad ?: mesh?.corners ?: Quad.Full
    val current by rememberUpdatedState(quad)
    val currentMesh by rememberUpdatedState(mesh)
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Header(stringResource(R.string.borders), close) {
            Action(R.drawable.ic_check, stringResource(R.string.apply)) { apply(crop) }
        }
        Box(
            Modifier.fillMaxWidth().weight(1f).padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.aspectRatio(photo.width.toFloat() / photo.height)) {
                Image(
                    photo.asImageBitmap(),
                    stringResource(R.string.original),
                    Modifier.fillMaxSize(),
                )
                Canvas(
                    Modifier.matchParentSize().pointerInput(Unit) {
                        var corner = 0
                        var dragged = current
                        detectDragGestures(
                            onDragStart = { start ->
                                dragged = current
                                corner =
                                    current.corners.indices.minBy { i ->
                                        val p = current.corners[i]
                                        (Offset(p.x * size.width, p.y * size.height) - start)
                                            .getDistance()
                                    }
                            }
                        ) { change, amount ->
                            change.consume()
                            val p = dragged.corners[corner]
                            val proposed =
                                dragged.moving(
                                    corner,
                                    Point(
                                        p.x + amount.x / size.width,
                                        p.y + amount.y / size.height,
                                    ),
                                )
                            val contour = currentMesh
                            if (contour == null || contour.boundary(proposed) != null) {
                                dragged = proposed
                                crop = Crop.Manual(proposed, preserveCurves = contour != null)
                            }
                        }
                    }
                ) {
                    fun position(p: Point) = Offset(p.x * size.width, p.y * size.height)
                    val path = Path()
                    val boundary = mesh?.boundary(quad) ?: quad.corners
                    boundary.map(::position).forEachIndexed { i, p ->
                        if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
                    }
                    path.close()
                    drawPath(path, Blue.copy(.10f))
                    drawPath(path, Blue, style = Stroke(2.dp.toPx()))
                    quad.corners.forEach {
                        drawCircle(Blue, 10.dp.toPx(), position(it))
                        drawCircle(Color.White, 6.dp.toPx(), position(it))
                    }
                }
            }
        }
        Text(stringResource(R.string.drag_hint), fontSize = 14.sp, color = Muted)
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                mesh != null,
                { crop = Crop.Auto },
                { Text(stringResource(R.string.curves)) },
                enabled = source.auto != null,
            )
            FilterChip(
                crop is Crop.Manual && mesh == null,
                { crop = Crop.Manual(quad) },
                { Text(stringResource(R.string.corners)) },
            )
            FilterChip(
                crop == Crop.Full,
                { crop = Crop.Full },
                { Text(stringResource(R.string.full)) },
            )
        }
        Primary(
            stringResource(R.string.apply),
            R.drawable.ic_check,
            Modifier.fillMaxWidth().padding(20.dp, 14.dp),
        ) {
            apply(crop)
        }
    }
}
