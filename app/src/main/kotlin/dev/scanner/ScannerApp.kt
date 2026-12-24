package dev.scanner

import android.app.Application
import android.content.Context
import dev.scanner.data.ScanStorage
import dev.scanner.engine.DocQuadNet
import dev.scanner.engine.FseNet
import dev.scanner.engine.ScanEngine
import dev.scanner.engine.UvDoc
import dev.scanner.feature.editor.EditorViewModel
import dev.scanner.feature.library.LibraryViewModel

class ScannerApp : Application() {
    val graph by lazy { AppGraph(this) }
}

class AppGraph(context: Context) {
    val detector = DocQuadNet(context)
    private val scans =
        ScanStorage(
            context,
            context.filesDir,
            ScanEngine(UvDoc(context), detector, FseNet(context)),
        )
    val pdf = scans::pdf

    fun editor() =
        EditorViewModel(scans.drafts, scans.pageImages, scans.importPages, scans.exportDocument)

    fun library() = LibraryViewModel(scans.documents, scans.pdfImages)
}
