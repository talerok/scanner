package dev.scanner.feature.library

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.scanner.core.Document
import dev.scanner.ui.*
import dev.scanner.ui.R

@Composable
fun SearchScreen(
    documents: List<Document>,
    render: suspend (Document, Int, Int) -> Bitmap,
    select: (Document) -> Unit,
    back: () -> Unit,
) {
    val query = rememberTextFieldState()
    val term = query.text.toString().trim()
    val matches =
        remember(documents, term) {
            if (term.isEmpty()) documents
            else documents.filter { it.name.contains(term, ignoreCase = true) }
        }
    BackHandler(onBack = back)
    Surface(Modifier.fillMaxSize(), color = Color.White, contentColor = Ink) {
        Box(contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 680.dp).fillMaxSize().padding(horizontal = 16.dp)) {
                SearchField(query, back)
                Row(
                    Modifier.fillMaxWidth()
                        .padding(start = 4.dp, end = 4.dp, top = 22.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(
                            if (term.isEmpty()) R.string.search_recent else R.string.search_results
                        ),
                        Modifier.weight(1f),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    if (term.isNotEmpty())
                        Text(
                            stringResource(R.string.search_count, matches.size),
                            color = Muted,
                            fontSize = 14.sp,
                        )
                }
                if (matches.isEmpty()) {
                    Column(
                        Modifier.fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(vertical = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Symbol(R.drawable.ic_search, color = Blue)
                        Text(
                            stringResource(R.string.empty_results),
                            Modifier.padding(top = 12.dp),
                            fontWeight = FontWeight.Bold,
                        )
                        if (term.isNotEmpty())
                            Text(
                                stringResource(R.string.search_suggestion),
                                color = Muted,
                                fontSize = 14.sp,
                            )
                    }
                } else {
                    // Reset only the scroll position. Keep thumbnails of matching documents.
                    val scroll = key(term) { rememberLazyListState() }
                    LazyColumn(state = scroll, contentPadding = PaddingValues(bottom = 16.dp)) {
                        itemsIndexed(matches, key = { _, doc -> doc.id.toString() }) { index, doc ->
                            if (index > 0) HorizontalDivider(color = Color(0xFFE6E9F1))
                            SearchResult(doc, term, render) { select(doc) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchField(query: TextFieldState, back: () -> Unit) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    var firstOpen by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        if (firstOpen) {
            focus.requestFocus()
            firstOpen = false
        }
    }
    Row(
        Modifier.fillMaxWidth()
            .padding(top = 8.dp)
            .background(Color(0xFFF2F4F9), RoundedCornerShape(18.dp))
            .heightIn(min = 56.dp)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Action(R.drawable.ic_back, stringResource(R.string.search_close), onClick = back)
        BasicTextField(
            state = query,
            modifier = Modifier.weight(1f).focusRequester(focus),
            lineLimits = TextFieldLineLimits.SingleLine,
            textStyle = LocalTextStyle.current.copy(fontSize = 17.sp, color = Ink),
            cursorBrush = SolidColor(Blue),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            onKeyboardAction = { focusManager.clearFocus() },
            decorator = { input ->
                Box(
                    Modifier.fillMaxWidth().heightIn(min = 52.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (query.text.isEmpty())
                        Text(
                            stringResource(R.string.search_hint),
                            color = Muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    input()
                }
            },
        )
        if (query.text.isNotEmpty())
            Action(R.drawable.ic_close, stringResource(R.string.search_clear)) {
                query.clearText()
                focus.requestFocus()
                keyboard?.show()
            }
    }
}

@Composable
private fun SearchResult(
    doc: Document,
    term: String,
    render: suspend (Document, Int, Int) -> Bitmap,
    select: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .clickable(onClick = select)
            .padding(vertical = 11.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier.size(52.dp, 64.dp)
                .background(Color(0xFFEEF1F7), RoundedCornerShape(10.dp))
                .padding(7.dp),
            contentAlignment = Alignment.Center,
        ) {
            Thumbnail(doc.id) { render(doc, 0, 224) }
        }
        Column(Modifier.weight(1f)) {
            Text(
                highlight(doc.name, term),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                stringResource(R.string.doc_info, documentDate(doc.createdAt), doc.pageCount),
                Modifier.padding(top = 3.dp),
                color = Muted,
                fontSize = 13.sp,
            )
        }
        Symbol(R.drawable.ic_next, color = Muted)
    }
}

private fun highlight(name: String, term: String) = buildAnnotatedString {
    append(name)
    if (term.isEmpty()) return@buildAnnotatedString
    var start = name.indexOf(term, ignoreCase = true)
    while (start >= 0) {
        val end = start + term.length
        addStyle(SpanStyle(color = Blue, background = Pale), start, end)
        start = name.indexOf(term, startIndex = end, ignoreCase = true)
    }
}
