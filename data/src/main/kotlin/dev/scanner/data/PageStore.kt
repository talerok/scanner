package dev.scanner.data

import dev.scanner.api.*
import dev.scanner.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

internal class PageStore(
    private val files: ScanFiles,
    private val drafts: DraftRepository,
    private val processor: ImageProcessor,
    private val io: CoroutineDispatcher,
    private val cpu: CoroutineDispatcher,
    private val memory: Semaphore,
) : PageImporter, PageImages {
    override suspend fun append(draft: Draft, source: ImageInput): Draft {
        if (draft.revision != drafts.load().revision) throw ScanFailure.Conflict()
        val id = PageId()
        val row = CleanupRow(id.toString(), "page")
        val marker = withContext(io) { files.begin(row) }
        try {
            withContext(io) { files.copy(id, source) }
            val detected = memory.withPermit {
                withContext(cpu) { processor.analyze(files.source(id), files.grid(id)) }
            }
            val page = Page(id, if (detected) Crop.Auto else Crop.Full)
            return drafts.commit(draft.append(page))
        } finally {
            // Cancellation can arrive after the SQL transaction committed.
            withContext(io + NonCancellable) {
                if (drafts.load().pages.any { it.id == id } || files.remove(row)) marker.delete()
            }
        }
    }

    override suspend fun preview(page: Page, limit: Int) = memory.withPermit {
        withContext(cpu) {
            processor.render(files.source(page.id), files.grid(page.id), page, limit)
        }
    }

    override suspend fun original(page: Page) = memory.withPermit {
        withContext(cpu) { processor.original(files.source(page.id), files.grid(page.id)) }
    }
}
