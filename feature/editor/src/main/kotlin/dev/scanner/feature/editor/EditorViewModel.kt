package dev.scanner.feature.editor

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.scanner.api.CropSource
import dev.scanner.api.PageImages
import dev.scanner.core.*
import dev.scanner.ui.Progress
import dev.scanner.ui.R
import dev.scanner.ui.messageId
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

sealed interface EditorAction {
    data object Rotate : EditorAction

    data object Remove : EditorAction

    data object Discard : EditorAction

    data object OpenCrop : EditorAction

    data object CloseCrop : EditorAction

    data class SetCrop(val value: Crop) : EditorAction

    data class SetFilter(val value: Filter) : EditorAction

    data class Select(val index: Int) : EditorAction

    data class Move(val index: Int) : EditorAction

    data class Save(val name: String) : EditorAction
}

data class EditorState(
    val draft: Draft = Draft(),
    val ready: Boolean = false,
    val busy: Progress? = null,
    val message: Int? = null,
    val published: Document? = null,
    val preview: Bitmap? = null,
    val previewFailed: Boolean = false,
    val original: CropSource? = null,
)

class EditorViewModel(
    private val drafts: DraftRepository,
    private val images: PageImages,
    private val importPages: ImportPages,
    private val exportDocument: ExportDocument,
) : ViewModel() {
    private val mutable = MutableStateFlow(EditorState())
    val state = mutable.asStateFlow()
    private var rendering: Job? = null

    init {
        load()
    }

    fun load() = task(Progress(R.string.loading)) { show(drafts.load()) }

    fun clearMessage() = mutable.update { it.copy(message = null) }

    fun acknowledgePublication() = mutable.update { it.copy(published = null) }

    fun import(inputs: List<ImageInput>, cleanup: () -> Unit = {}) {
        if (inputs.isEmpty()) return
        task(Progress(R.string.analyzing, 1, inputs.size)) {
            try {
                val checkEdges =
                    importPages(state.value.draft, inputs) { draft, count ->
                        mutable.update {
                            it.copy(
                                draft = draft,
                                busy =
                                    Progress(
                                        R.string.analyzing,
                                        minOf(count + 1, inputs.size),
                                        inputs.size,
                                    ),
                            )
                        }
                    }
                if (checkEdges) mutable.update { it.copy(message = R.string.edges) }
            } finally {
                cleanup()
                show(state.value.draft)
            }
        }
    }

    fun dispatch(action: EditorAction) {
        val draft = state.value.draft
        val page = draft.current ?: return
        when (action) {
            EditorAction.OpenCrop ->
                task(Progress(R.string.loading)) {
                    val source = images.original(page)
                    mutable.update { it.copy(original = source) }
                }
            EditorAction.CloseCrop -> mutable.update { it.copy(original = null) }
            is EditorAction.Save ->
                task(Progress(R.string.exporting, 1, draft.pages.size)) {
                    val publication =
                        exportDocument(draft, action.name) { number ->
                            mutable.update {
                                it.copy(
                                    busy = Progress(R.string.exporting, number, draft.pages.size)
                                )
                            }
                        }
                    show(publication.draft)
                    mutable.update { it.copy(published = publication.document) }
                }
            else ->
                task(Progress(R.string.saving)) {
                    val change =
                        when (action) {
                            EditorAction.Rotate -> draft.replace(page.rotated())
                            EditorAction.Remove -> draft.remove()
                            EditorAction.Discard -> draft.cleared()
                            is EditorAction.SetCrop -> draft.replace(page.copy(crop = action.value))
                            is EditorAction.SetFilter ->
                                draft.replace(page.copy(filter = action.value))
                            is EditorAction.Select -> draft.copy(index = action.index)
                            is EditorAction.Move -> draft.move(action.index)
                        }
                    show(drafts.commit(change))
                }
        }
    }

    private fun show(draft: Draft) {
        rendering?.cancel()
        mutable.update {
            it.copy(
                draft = draft,
                ready = true,
                preview = null,
                previewFailed = false,
                original = null,
            )
        }
        val page = draft.current ?: return
        rendering = viewModelScope.launch {
            try {
                val bitmap = images.preview(page)
                ensureActive()
                mutable.update { it.copy(preview = bitmap) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                mutable.update { it.copy(previewFailed = true, message = e.messageId()) }
            }
        }
    }

    private fun task(progress: Progress, block: suspend () -> Unit) {
        if (state.value.busy != null) {
            mutable.update { it.copy(message = R.string.busy) }
            return
        }
        mutable.update { it.copy(busy = progress) }
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is ScanFailure.Conflict) {
                    try {
                        show(drafts.load())
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (_: Exception) {
                        mutable.update { it.copy(ready = false, message = R.string.storage) }
                        return@launch
                    }
                }
                mutable.update { it.copy(message = e.messageId()) }
            } finally {
                mutable.update { it.copy(busy = null) }
            }
        }
    }
}
