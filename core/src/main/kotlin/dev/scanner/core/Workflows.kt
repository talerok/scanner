package dev.scanner.core

import java.io.InputStream
import kotlinx.coroutines.flow.Flow

sealed class ScanFailure(cause: Throwable? = null) : Exception(cause) {
    class Conflict : ScanFailure()

    class BadImage(cause: Throwable? = null) : ScanFailure(cause)

    class TooLarge : ScanFailure()

    class Storage(cause: Throwable) : ScanFailure(cause)

    class Shadow(cause: Throwable) : ScanFailure(cause)

    class Processing(cause: Throwable) : ScanFailure(cause)

    class Export(cause: Throwable) : ScanFailure(cause)
}

class ImageInput(val hint: CaptureHint? = null, val open: () -> InputStream)

interface DraftRepository {
    suspend fun load(): Draft

    suspend fun commit(change: Draft): Draft
}

interface DocumentRepository {
    fun observe(): Flow<List<Document>>

    suspend fun delete(document: Document)
}

fun interface PageImporter {
    suspend fun append(draft: Draft, source: ImageInput): Draft
}

data class Publication(val document: Document, val draft: Draft)

fun interface PdfPublisher {
    suspend fun publish(draft: Draft, title: String, progress: (Int) -> Unit): Publication
}

/** Commit one page at a time so an interrupted batch remains editable. */
class ImportPages(private val importer: PageImporter) {
    suspend operator fun invoke(
        initial: Draft,
        inputs: List<ImageInput>,
        onCommitted: (Draft, Int) -> Unit,
    ): Boolean {
        var draft = initial
        var checkEdges = false
        inputs.forEachIndexed { index, input ->
            draft = importer.append(draft, input)
            if (draft.current?.crop == Crop.Full) checkEdges = true
            onCommitted(draft, index + 1)
        }
        return checkEdges
    }
}

class ExportDocument(private val publisher: PdfPublisher) {
    suspend operator fun invoke(draft: Draft, title: String, progress: (Int) -> Unit): Publication {
        val name = title.trim().removeSuffix(".pdf").trim()
        require(
            name.isNotEmpty() && name.length <= 90 && name.none { it.isISOControl() || it in "/\\" }
        )
        require(draft.pages.isNotEmpty())
        return publisher.publish(draft, name, progress)
    }
}
