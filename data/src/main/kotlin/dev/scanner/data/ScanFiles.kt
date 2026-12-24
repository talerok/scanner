package dev.scanner.data

import android.util.AtomicFile
import dev.scanner.core.*
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive

internal class ScanFiles(val root: File) {
    private val work = File(root, "pages")
    private val library = File(root, "library")
    private val pending = File(root, "pending")

    fun prepare() {
        for (dir in listOf(work, library, pending)) {
            if (!dir.isDirectory && !dir.mkdirs())
                throw IOException("Cannot create storage directory")
        }
    }

    fun finishMigration() = AtomicFile(File(root, "catalog.json")).delete()

    fun source(id: PageId) = File(work, "$id.photo")

    fun grid(id: PageId) = File(work, "$id.grid")

    fun pdf(id: DocumentId) = File(library, "$id.pdf")

    fun partial(id: DocumentId) = File(library, "$id.part")

    /** A marker survives a crash between creating a file and attaching it to a Room row. */
    fun begin(row: CleanupRow): File =
        File(pending, "${row.id}.${row.kind}").also {
            check(it.createNewFile())
        }

    suspend fun recover(dao: CatalogDao) {
        val pages = dao.pages().map(PageRow::id).toSet()
        for (marker in pending.listFiles().orEmpty()) {
            val row = CleanupRow(marker.nameWithoutExtension, marker.extension)
            val attached =
                when (row.kind) {
                    "page" -> row.id in pages
                    "document" -> dao.published(row.id)
                    else -> continue
                }
            if (attached || remove(row)) marker.delete()
        }
    }

    fun remove(row: CleanupRow): Boolean {
        val uuid = UUID.fromString(row.id)
        val paths =
            when (row.kind) {
                "page" -> listOf(source(PageId(uuid)), grid(PageId(uuid)))
                "document" -> listOf(pdf(DocumentId(uuid)), partial(DocumentId(uuid)))
                else -> return false
            }
        return paths.all { !it.exists() || it.delete() }
    }

    suspend fun copy(id: PageId, input: ImageInput) {
        input.open().use { stream ->
            source(id).outputStream().use { output ->
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    coroutineContext.ensureActive()
                    val size = stream.read(buffer)
                    if (size == -1) break
                    total += size
                    if (total > 100L * 1024 * 1024) throw ScanFailure.TooLarge()
                    output.write(buffer, 0, size)
                }
                output.fd.sync()
            }
        }
    }
}
