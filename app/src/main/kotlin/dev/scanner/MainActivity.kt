package dev.scanner

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.scanner.core.Document
import dev.scanner.core.ImageInput
import dev.scanner.core.PageDetector
import dev.scanner.feature.capture.CameraScreen
import dev.scanner.feature.editor.Editor
import dev.scanner.feature.editor.EditorViewModel
import dev.scanner.feature.library.*
import dev.scanner.ui.*
import dev.scanner.ui.R
import java.io.File
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private val graph
        get() = (application as ScannerApp).graph

    private val editor by
        viewModels<EditorViewModel> {
            viewModelFactory { initializer { graph.editor() } }
        }
    private val library by
        viewModels<LibraryViewModel> {
            viewModelFactory { initializer { graph.library() } }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme(
                colorScheme =
                    lightColorScheme(
                        primary = Blue,
                        background = Background,
                        surface = Color.White,
                        onSurface = Ink,
                        onBackground = Ink,
                        secondaryContainer = Pale,
                    )
            ) {
                Scanner(editor, library, graph.pdf, graph.detector, graph.dewarper::prepare)
            }
        }
    }
}

@Composable
internal fun Scanner(
    editor: EditorViewModel,
    library: LibraryViewModel,
    pdf: (Document) -> File,
    detector: PageDetector,
    prepareCapture: () -> Unit = {},
) {
    val context = LocalContext.current
    val resolver = context.contentResolver
    val edit by editor.state.collectAsStateWithLifecycle()
    val shelf by library.state.collectAsStateWithLifecycle()
    val nav = rememberSaveable(saver = Navigation.saver) { Navigation() }
    val screens = rememberSaveableStateHolder()
    val ready = edit.ready && shelf.ready && !shelf.failed
    val busy = edit.busy ?: shelf.busy
    val camera = nav.current == Route.Camera
    LaunchedEffect(camera) { if (camera) prepareCapture() }
    val window = LocalActivity.current?.window
    SideEffect {
        window?.let {
            val controller = WindowCompat.getInsetsController(it, it.decorView)
            controller.isAppearanceLightStatusBars = !camera
            controller.isAppearanceLightNavigationBars = !camera
        }
    }
    val permission =
        rememberLauncherForActivityResult(RequestPermission()) { allowed ->
            if (allowed) nav.camera() else library.message(R.string.camera_denied)
        }
    val openCamera: () -> Unit = {
        if (
            context.checkSelfPermission(Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        ) {
            nav.camera()
        } else permission.launch(Manifest.permission.CAMERA)
    }
    var pendingPhotos by rememberSaveable { mutableStateOf(emptyList<Uri>()) }
    var pendingExport by rememberSaveable { mutableStateOf<Uri?>(null) }
    var target by rememberSaveable { mutableStateOf<String?>(null) }
    val picker =
        rememberLauncherForActivityResult(PickMultipleVisualMedia(20)) { pendingPhotos = it }
    val gallery: () -> Unit = {
        prepareCapture()
        picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
    }
    val export =
        rememberLauncherForActivityResult(CreateDocument("application/pdf")) {
            pendingExport = it
            if (it == null) target = null
        }
    val download: (Document) -> Unit = {
        target = it.id.toString()
        export.launch("${it.name}.pdf")
    }
    val share: (Document) -> Unit = { doc ->
        val uri =
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.pdf",
                pdf(doc),
                "${doc.name}.pdf",
            )
        val intent =
            Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        context.startActivity(Intent.createChooser(intent, null))
    }

    LaunchedEffect(ready, busy, pendingExport, pendingPhotos) {
        if (!ready || busy != null) return@LaunchedEffect
        val uri = pendingExport
        if (uri != null) {
            val doc = shelf.documents.find { it.id.toString() == target }
            target = null
            pendingExport = null
            if (doc == null) {
                library.message(R.string.missing)
                return@LaunchedEffect
            }
            library.copyTo {
                pdf(doc).inputStream().use { input ->
                    requireNotNull(resolver.openOutputStream(uri, "wt")).use { input.copyTo(it) }
                }
            }
        } else if (pendingPhotos.isNotEmpty()) {
            val sources = pendingPhotos.map { photo ->
                ImageInput { requireNotNull(resolver.openInputStream(photo)) }
            }
            pendingPhotos = emptyList()
            editor.import(sources)
            nav.editor()
        }
    }
    LaunchedEffect(ready, busy, edit.published, edit.draft.current, nav.current, shelf.documents) {
        if (!ready || busy != null) return@LaunchedEffect
        val published = edit.published
        val route = nav.current
        when {
            published != null ->
                if (published in shelf.documents) {
                    nav.viewer(published.id)
                    editor.acknowledgePublication()
                }
            route == Route.Editor && edit.draft.current == null -> nav.back()
            route is Route.Viewer && shelf.documents.none { it.id == route.id } -> nav.back()
        }
    }
    val snack = remember { SnackbarHostState() }
    val notification = (edit.message ?: shelf.message)?.let { stringResource(it) }
    LaunchedEffect(notification) {
        if (notification == null) return@LaunchedEffect
        snack.showSnackbar(notification)
        if (edit.message != null) editor.clearMessage() else library.message(null)
    }
    val background =
        when (nav.current) {
            Route.Camera -> Dark
            Route.Search -> Color.White
            else -> Background
        }
    Box(Modifier.fillMaxSize().background(background).safeDrawingPadding()) {
        if (!ready) {
            if (shelf.failed || (!edit.ready && edit.busy == null)) {
                Button(
                    onClick = {
                        editor.load()
                        library.load()
                    },
                    Modifier.align(Alignment.Center),
                ) {
                    Text(stringResource(R.string.retry))
                }
            }
        } else
            when (val route = nav.current) {
                Route.Camera ->
                    CameraScreen(
                        detector,
                        edit.draft,
                        edit.preview,
                        nav::back,
                        nav::editor,
                        gallery,
                        { id -> library.message(id) },
                    ) { file, hint ->
                        editor.import(listOf(ImageInput(hint, file::inputStream))) { file.delete() }
                        nav.editor()
                    }
                is Route.Viewer ->
                    shelf.documents
                        .find { it.id == route.id }
                        ?.let { doc ->
                            PdfScreen(
                                doc,
                                library::render,
                                nav::back,
                                { share(doc) },
                                { download(doc) },
                                { library.delete(doc) },
                            )
                        }
                Route.Editor -> Editor(edit, editor::dispatch, openCamera, gallery, nav::back)
                Route.Search ->
                    screens.SaveableStateProvider("search") {
                        SearchScreen(
                            documents = shelf.documents,
                            render = library::render,
                            select = { nav.viewer(it.id) },
                            back = {
                                screens.removeState("search")
                                nav.back()
                            },
                        )
                    }
                Route.Library ->
                    screens.SaveableStateProvider("library") {
                        Library(
                            shelf.documents,
                            library::render,
                            edit.draft.pages.size,
                            edit.preview,
                            nav::editor,
                            { editor.dispatch(dev.scanner.feature.editor.EditorAction.Discard) },
                            openCamera,
                            gallery,
                            nav::search,
                            { nav.viewer(it.id) },
                            share,
                            download,
                            library::delete,
                        )
                    }
            }
        SnackbarHost(snack, Modifier.align(Alignment.BottomCenter).padding(12.dp))
        busy?.let { Busy(it) }
    }
}

@Composable
private fun Busy(progress: Progress) {
    BackHandler {}
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(160)
        visible = true
    }
    if (visible)
        androidx.compose.ui.window.Dialog(onDismissRequest = {}) {
            Surface(shape = Shape) {
                Row(Modifier.padding(24.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(16.dp))
                    Text(stringResource(progress.label, progress.index, progress.total))
                }
            }
        }
}
