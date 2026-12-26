package dev.scanner

import android.graphics.Bitmap
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import dev.scanner.api.PageImages
import dev.scanner.core.*
import dev.scanner.feature.editor.EditorViewModel
import dev.scanner.feature.library.LibraryViewModel
import kotlinx.coroutines.flow.flowOf
import org.junit.Rule
import org.junit.Test

class LibrarySearchTest {
    @get:Rule val compose = createComposeRule()

    private val field
        get() = compose.onNode(hasSetTextAction())

    private fun openSearch() {
        val names =
            listOf("Договор аренды", "Квитанция", "Договор на услуги") +
                List(20) { "Договор № ${it+1}" }
        val documents = names.map { Document(DocumentId(), it, System.currentTimeMillis(), 1) }
        val image = Bitmap.createBitmap(96, 128, Bitmap.Config.ARGB_8888)
        val library =
            LibraryViewModel(
                object : DocumentRepository {
                    override fun observe() = flowOf(documents)

                    override suspend fun delete(document: Document) = error("Unexpected delete")
                }
            ) { _, _, _ ->
                image
            }
        val editor =
            EditorViewModel(
                object : DraftRepository {
                    override suspend fun load() = Draft()

                    override suspend fun commit(change: Draft) = error("Unexpected commit")
                },
                object : PageImages {
                    override suspend fun preview(page: Page, limit: Int) = error("Unexpected draft")

                    override suspend fun original(page: Page) = error("Unexpected draft")
                },
                ImportPages { _, _ -> error("Unexpected import") },
                ExportDocument { _, _, _ -> error("Unexpected export") },
            )
        compose.setContent {
            MaterialTheme {
                Scanner(editor, library, { error("Unexpected share") }, { _, _ -> null })
            }
        }
        compose.onNodeWithContentDescription("Поиск").performClick()
        field.assertIsFocused()
        compose.onNodeWithText("Недавние документы").assertIsDisplayed()
        compose.onNodeWithText("Сканировать").assertDoesNotExist()
    }

    @Test
    fun filtersImmediatelyAndClearsWithoutLeavingSearch() {
        openSearch()
        field.performTextInput("  ДОг  ")
        compose.onNodeWithText("Найдено 22").assertIsDisplayed()
        compose.onNodeWithText("Договор аренды").assertIsDisplayed()
        compose.onNodeWithText("Квитанция").assertDoesNotExist()
        field.performTextReplacement("нет совпадений")
        compose.onNodeWithText("Ничего не найдено").assertIsDisplayed()
        field.performImeAction()
        field.assertIsNotFocused()
        compose.onNodeWithContentDescription("Очистить запрос").performClick()
        field.assertIsFocused()
        compose.onNodeWithText("Квитанция").assertIsDisplayed()
    }

    @Test
    fun returningFromPdfRestoresResultsAndClosingEndsTheSearch() {
        openSearch()
        field.performTextInput("дог")
        field.performImeAction()
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(14)
        compose.onNodeWithText("Договор № 13").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("Назад").performClick()
        compose.onNodeWithText("Договор № 13").assertIsDisplayed()
        field.assertTextContains("дог").assertIsNotFocused()
        compose.onNodeWithContentDescription("Закрыть поиск").performClick()
        compose.onNodeWithText("Документы").assertIsDisplayed()
        compose.onNodeWithContentDescription("Поиск").performClick()
        field.assertIsFocused()
        compose.onNodeWithText("Недавние документы").assertIsDisplayed()
    }
}
