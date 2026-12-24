package dev.scanner.feature.library

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import dev.scanner.core.Document
import dev.scanner.ui.*
import dev.scanner.ui.R
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun Library(
    documents: List<Document>,
    render: suspend (Document, Int, Int) -> Bitmap,
    draftSize: Int,
    preview: Bitmap?,
    resume: () -> Unit,
    discard: () -> Unit,
    camera: () -> Unit,
    gallery: () -> Unit,
    select: (Document) -> Unit,
    share: (Document) -> Unit,
    download: (Document) -> Unit,
    delete: (Document) -> Unit,
) {
    var list by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf<String?>(null) }
    var discardDialog by rememberSaveable { mutableStateOf(false) }
    var remove by remember { mutableStateOf<Document?>(null) }
    BackHandler(query != null) { query = null }
    Column(
        Modifier.fillMaxSize().padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 68.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (query == null) {
                Image(painterResource(R.drawable.logo), null, Modifier.size(36.dp))
                Text(
                    "Scanner",
                    Modifier.weight(1f).padding(start = 10.dp),
                    fontWeight = FontWeight.Bold,
                    fontSize = 23.sp,
                )
                if (draftSize > 0)
                    Action(R.drawable.ic_delete, stringResource(R.string.discard_draft)) {
                        discardDialog = true
                    }
                if (documents.isNotEmpty())
                    Action(R.drawable.ic_search, stringResource(R.string.search)) { query = "" }
            } else {
                OutlinedTextField(
                    query.orEmpty(),
                    { query = it },
                    Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.search_hint)) },
                    shape = Shape,
                    trailingIcon = {
                        Action(R.drawable.ic_close, stringResource(R.string.search_close)) {
                            query = null
                        }
                    },
                )
            }
        }
        if (draftSize > 0) {
            Surface(
                onClick = resume,
                color = Pale,
                contentColor = Blue,
                shape = Shape,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Symbol(R.drawable.ic_scan)
                    Text(
                        stringResource(R.string.resume, draftSize),
                        Modifier.weight(1f).padding(horizontal = 10.dp),
                        fontWeight = FontWeight.Medium,
                    )
                    Symbol(R.drawable.ic_next)
                }
            }
        }
        if (documents.isEmpty() && draftSize > 0) {
            Box(
                Modifier.weight(1f).fillMaxWidth().padding(16.dp, 24.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (preview != null) {
                    Image(
                        preview.asImageBitmap(),
                        stringResource(R.string.open_draft),
                        Modifier.aspectRatio(preview.width.toFloat() / preview.height)
                            .shadow(8.dp)
                            .background(Color.White)
                            .clickable(onClick = resume),
                    )
                } else Symbol(R.drawable.ic_scan, color = Muted)
            }
        } else if (documents.isEmpty())
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                FirstScan()
            }
        else {
            Row(
                Modifier.fillMaxWidth().padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.documents),
                    Modifier.weight(1f),
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-1).sp,
                )
                Action(
                    if (list) R.drawable.ic_grid else R.drawable.ic_list,
                    if (list) stringResource(R.string.grid) else stringResource(R.string.list),
                ) {
                    list = !list
                }
            }
            val results = documents.filter {
                it.name.contains(query.orEmpty().trim(), ignoreCase = true)
            }
            if (results.isEmpty()) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.empty_results), color = Muted)
                }
            } else
                LazyVerticalGrid(
                    columns = if (list) GridCells.Fixed(1) else GridCells.Adaptive(146.dp),
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    items(results, key = { it.id.toString() }) { doc ->
                        DocumentCard(
                            doc,
                            list,
                            render,
                            { select(doc) },
                            { share(doc) },
                            { download(doc) },
                            { remove = doc },
                        )
                    }
                }
        }
        Row(
            Modifier.fillMaxWidth().widthIn(max = 540.dp).padding(vertical = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                onClick = gallery,
                modifier = Modifier.size(60.dp),
                shape = Shape,
                color = Color.White,
                border = BorderStroke(1.dp, Color(0xFFDFE2E9)),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Symbol(R.drawable.ic_photo, stringResource(R.string.gallery))
                }
            }
            Primary(
                if (draftSize > 0) stringResource(R.string.add_page)
                else stringResource(R.string.scan),
                R.drawable.ic_scan,
                Modifier.weight(1f),
                camera,
            )
        }
    }
    if (discardDialog)
        Confirm(
            stringResource(R.string.discard_draft),
            stringResource(R.string.discard_body),
            { discardDialog = false },
        ) {
            discardDialog = false
            discard()
        }
    remove?.let { doc ->
        Confirm(
            stringResource(R.string.delete_doc),
            stringResource(R.string.delete_body, doc.name),
            { remove = null },
        ) {
            remove = null
            delete(doc)
        }
    }
}

@Composable
private fun DocumentCard(
    doc: Document,
    list: Boolean,
    render: suspend (Document, Int, Int) -> Bitmap,
    select: () -> Unit,
    share: () -> Unit,
    download: () -> Unit,
    delete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val preview: @Composable (Modifier) -> Unit = { modifier ->
        Box(
            modifier.background(Color(0xFFEDF0F5), RoundedCornerShape(14.dp)).padding(10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Thumbnail(doc.id) { render(doc, 0, 480) }
        }
    }
    Surface(onClick = select, shape = Shape, color = Color.White) {
        Column(Modifier.padding(8.dp)) {
            if (!list) preview(Modifier.fillMaxWidth().aspectRatio(.89f))
            Row(
                Modifier.fillMaxWidth().padding(top = if (list) 0.dp else 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (list) preview(Modifier.size(64.dp, 80.dp))
                Column(Modifier.weight(1f).padding(start = 6.dp)) {
                    Text(
                        doc.name,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        stringResource(R.string.doc_info, date(doc.createdAt), doc.pageCount),
                        color = Muted,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                    )
                }
                Box {
                    Action(R.drawable.ic_more, stringResource(R.string.actions)) { menu = true }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem(
                            { Text(stringResource(R.string.share)) },
                            {
                                menu = false
                                share()
                            },
                        )
                        DropdownMenuItem(
                            { Text(stringResource(R.string.save_copy)) },
                            {
                                menu = false
                                download()
                            },
                        )
                        DropdownMenuItem(
                            { Text(stringResource(R.string.delete)) },
                            {
                                menu = false
                                delete()
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun date(time: Long): String {
    val day = Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate()
    val now = LocalDate.now()
    return when (day) {
        now -> stringResource(R.string.today)
        now.minusDays(1) -> stringResource(R.string.yesterday)
        else -> day.format(DateTimeFormatter.ofPattern("dd.MM.yy", Locale.ROOT))
    }
}

@Composable
private fun FirstScan() {
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Canvas(Modifier.size(236.dp)) {
            scale(size.width / 236f, pivot = Offset.Zero) {
                drawCircle(Pale, 118f, Offset(118f, 118f))
                rotate(-13f, Offset(118f, 118f)) {
                    drawRoundRect(
                        Color(0xFF9DB2FF),
                        Offset(52f, 46f),
                        Size(126f, 154f),
                        CornerRadius(14f),
                    )
                }
                rotate(7f, Offset(118f, 118f)) {
                    val sheet =
                        Path().apply {
                            moveTo(66f, 38f)
                            lineTo(150f, 38f)
                            lineTo(185f, 73f)
                            lineTo(185f, 184f)
                            quadraticTo(185f, 196f, 173f, 196f)
                            lineTo(66f, 196f)
                            quadraticTo(54f, 196f, 54f, 184f)
                            lineTo(54f, 50f)
                            quadraticTo(54f, 38f, 66f, 38f)
                        }
                    drawPath(sheet, Brush.verticalGradient(listOf(Color.White, Pale), 88f, 188f))
                    drawPath(
                        Path().apply {
                            moveTo(150f, 38f)
                            lineTo(150f, 63f)
                            quadraticTo(150f, 73f, 160f, 73f)
                            lineTo(185f, 73f)
                        },
                        Color(0xFFB7C7FF),
                    )
                    drawLine(Blue, Offset(73f, 69f), Offset(116f, 69f), 9f, StrokeCap.Round)
                    listOf(92, 75, 88, 52).forEachIndexed { i, length ->
                        val y = 95f + i * 14
                        drawLine(
                            Color(0xFFB7C7FF),
                            Offset(73f, y),
                            Offset(73f + length, y),
                            5f,
                            StrokeCap.Round,
                        )
                    }
                    drawPath(
                        Path().apply {
                            moveTo(110f, 174f)
                            cubicTo(155f, 116f, 101f, 207f, 140f, 161f)
                            quadraticTo(136f, 183f, 162f, 161f)
                        },
                        Blue,
                        style = Stroke(2.5f, cap = StrokeCap.Round),
                    )
                }
                repeat(4) { i ->
                    rotate(90f * i, Offset(118f, 118f)) {
                        drawPath(
                            Path().apply {
                                moveTo(22f, 54f)
                                lineTo(22f, 35f)
                                quadraticTo(22f, 22f, 35f, 22f)
                                lineTo(54f, 22f)
                            },
                            Blue,
                            style = Stroke(5f, cap = StrokeCap.Round),
                        )
                    }
                }
                drawRect(
                    Brush.verticalGradient(listOf(Color.Transparent, Blue.copy(.26f)), 92f, 141f),
                    Offset(15f, 92f),
                    Size(206f, 49f),
                )
                drawLine(Blue, Offset(15f, 141f), Offset(221f, 141f), 4f, StrokeCap.Round)
            }
        }
        Text(
            stringResource(R.string.first_scan),
            Modifier.padding(top = 24.dp),
            fontWeight = FontWeight.Bold,
            fontSize = 28.sp,
        )
        Text(
            stringResource(R.string.first_help),
            Modifier.padding(top = 12.dp),
            textAlign = TextAlign.Center,
            color = Muted,
            lineHeight = 23.sp,
        )
    }
}
