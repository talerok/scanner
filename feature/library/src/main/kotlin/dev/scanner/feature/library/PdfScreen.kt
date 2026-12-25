package dev.scanner.feature.library

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import dev.scanner.core.Document
import dev.scanner.ui.*
import dev.scanner.ui.R

@Composable
fun PdfScreen(
    doc: Document,
    render: suspend (Document, Int, Int) -> Bitmap,
    back: () -> Unit,
    share: () -> Unit,
    download: () -> Unit,
    delete: () -> Unit,
) {
    var index by rememberSaveable(doc.id) { mutableIntStateOf(0) }
    var removing by remember { mutableStateOf(false) }
    BackHandler(onBack = back)
    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
        Header(doc.name, back) {
            Action(R.drawable.ic_delete, stringResource(R.string.delete_pdf)) { removing = true }
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Loading(doc.id to index, { render(doc, index, 2000) }) { image ->
                ZoomPage(image, index, doc.pageCount) { index = it }
            }
        }
        Counter(index, doc.pageCount) { index = it }
        Row(
            Modifier.widthIn(max = 540.dp).fillMaxWidth().padding(20.dp, 14.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                onClick = share,
                shape = Shape,
                color = Color.White,
                modifier = Modifier.size(60.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Symbol(R.drawable.ic_share, stringResource(R.string.share_pdf))
                }
            }
            Primary(
                stringResource(R.string.save_copy),
                R.drawable.ic_save,
                Modifier.weight(1f),
                download,
            )
        }
    }
    if (removing)
        Confirm(
            stringResource(R.string.delete_doc),
            stringResource(R.string.delete_body, doc.name),
            { removing = false },
            delete,
        )
}
