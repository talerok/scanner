package dev.scanner.feature.editor

import dev.scanner.api.PageImages
import dev.scanner.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*

@OptIn(ExperimentalCoroutinesApi::class)
class EditorViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()
    private val page = Page(PageId(), Crop.Full)
    private var stored = Draft().append(page)
    private val drafts =
        object : DraftRepository {
            override suspend fun load() = stored

            override suspend fun commit(change: Draft): Draft {
                if (stored.revision != change.revision) throw ScanFailure.Conflict()
                stored = change.copy(revision = change.revision + 1)
                return stored
            }
        }
    private val images =
        object : PageImages {
            override suspend fun preview(page: Page, limit: Int): Nothing =
                throw CancellationException()

            override suspend fun original(page: Page): Nothing = error("Unexpected request")
        }

    private fun model() =
        EditorViewModel(
            drafts,
            images,
            ImportPages { _, _ -> error("Unexpected request") },
            ExportDocument { _, _, _ -> throw ScanFailure.Export(IllegalStateException()) },
        )

    @Before fun setup() = Dispatchers.setMain(dispatcher)

    @After fun reset() = Dispatchers.resetMain()

    @Test
    fun conflictReloadsCurrentRevisionWithoutDeleting() {
        val editor = model()
        stored = stored.append(Page(PageId(), Crop.Full)).copy(revision = 1)
        editor.dispatch(EditorAction.Remove)
        assertEquals(2, stored.pages.size)
        assertEquals(stored, editor.state.value.draft)
        assertNotNull(editor.state.value.message)
        assertNull(editor.state.value.busy)
    }

    @Test
    fun editsSurviveExportFailure() {
        val editor = model()
        editor.dispatch(EditorAction.Rotate)
        editor.dispatch(EditorAction.SetFilter(Filter.MONO))
        editor.dispatch(EditorAction.Save("Test"))
        assertEquals(page.copy(filter = Filter.MONO, turns = 1), stored.current)
        assertEquals(stored, editor.state.value.draft)
        assertNull(editor.state.value.published)
        assertNotNull(editor.state.value.message)
    }
}
