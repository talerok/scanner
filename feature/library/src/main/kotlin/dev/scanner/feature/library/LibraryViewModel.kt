package dev.scanner.feature.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.scanner.api.PdfImages
import dev.scanner.core.Document
import dev.scanner.core.DocumentRepository
import dev.scanner.ui.Progress
import dev.scanner.ui.R
import dev.scanner.ui.messageId
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

data class LibraryState(
    val documents: List<Document> = emptyList(),
    val ready: Boolean = false,
    val busy: Progress? = null,
    val message: Int? = null,
    val failed: Boolean = false,
)

class LibraryViewModel(
    private val documents: DocumentRepository,
    private val images: PdfImages,
) : ViewModel() {
    private val mutable = MutableStateFlow(LibraryState())
    val state = mutable.asStateFlow()
    private var observation: Job? = null

    init {
        load()
    }

    fun load() {
        observation?.cancel()
        mutable.update { it.copy(failed = false) }
        observation =
            documents
                .observe()
                .catch { e ->
                    mutable.update { it.copy(message = e.messageId(), failed = true) }
                }
                .onEach { list ->
                    mutable.update { it.copy(documents = list, ready = true) }
                }
                .launchIn(viewModelScope)
    }

    suspend fun render(doc: Document, page: Int, limit: Int) = images.renderPdf(doc, page, limit)

    fun message(id: Int?) = mutable.update { it.copy(message = id) }

    fun delete(doc: Document) = task(R.string.deleting) { documents.delete(doc) }

    fun copyTo(copy: () -> Unit) =
        task(R.string.copying) {
            withContext(Dispatchers.IO) { copy() }
            message(R.string.copied)
        }

    private fun task(label: Int, block: suspend () -> Unit) {
        if (state.value.busy != null) return message(R.string.busy)
        mutable.update { it.copy(busy = Progress(label)) }
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message(e.messageId())
            } finally {
                mutable.update { it.copy(busy = null) }
            }
        }
    }
}
