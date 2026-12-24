package dev.scanner.data

import android.content.Context
import androidx.room.Room
import dev.scanner.api.*
import dev.scanner.core.*
import java.io.Closeable
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore

/** Application-scoped wiring. No database or inference implementation crosses the UI boundary. */
class ScanStorage(context: Context, root: File, processor: ImageProcessor) : Closeable {
    private val files = ScanFiles(root)
    private val db =
        Room.databaseBuilder(
                context.applicationContext,
                ScanDatabase::class.java,
                File(root, "scanner.db").absolutePath,
            )
            .build()
    private val io = Dispatchers.IO
    private val cpu = Dispatchers.Default
    private val memory = Semaphore(1)
    private val catalog = RoomCatalog(db, files, io)
    private val pages = PageStore(files, catalog, processor, io, cpu, memory)
    val drafts: DraftRepository = catalog
    val documents: DocumentRepository = catalog
    val pageImages: PageImages = pages
    val pdfImages: PdfImages = PdfReader(files, io)
    val importPages = ImportPages(pages)
    val exportDocument = ExportDocument(LocalPdfPublisher(files, catalog, processor, cpu, memory))

    fun pdf(doc: Document): File = files.pdf(doc.id)

    override fun close() = db.close()
}
