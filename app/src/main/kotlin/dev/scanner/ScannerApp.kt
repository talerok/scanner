package dev.scanner

import android.app.Application
import android.content.Context
import dev.scanner.data.ScanStorage
import dev.scanner.engine.ArbDr
import dev.scanner.engine.DocQuadNet
import dev.scanner.engine.FseNet
import dev.scanner.engine.ScanEngine
import dev.scanner.feature.editor.EditorViewModel
import dev.scanner.feature.library.LibraryViewModel
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ScannerApp : Application() {
    val graph by lazy { AppGraph(this) }

    override fun onCreate() {
        super.onCreate()
        CoroutineScope(Dispatchers.IO).launch { removeObsoleteWeights(noBackupFilesDir) }
    }
}

/** Older builds extracted two model files here. Draft grids live in a separate directory. */
internal fun removeObsoleteWeights(root: File) {
    val directory = File(root, "uvdoc-39c8284d")
    if (!directory.isDirectory) return
    for (name in listOf("UVDoc_grid.onnx", "UVDoc_grid.onnx.data")) {
        File(directory, name).delete()
        File(directory, "$name.tmp").delete()
    }
    directory.delete() // Only succeeds when empty.
}

class AppGraph(context: Context) {
    val detector = DocQuadNet(context)
    val dewarper = ArbDr(context)
    private val scans =
        ScanStorage(
            context,
            context.filesDir,
            ScanEngine(dewarper, detector, FseNet(context)),
        )
    val pdf = scans::pdf

    fun editor() =
        EditorViewModel(scans.drafts, scans.pageImages, scans.importPages, scans.exportDocument)

    fun library() = LibraryViewModel(scans.documents, scans.pdfImages)
}
