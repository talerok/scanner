package dev.scanner

import android.graphics.Bitmap
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import dev.scanner.core.*
import dev.scanner.feature.editor.*
import dev.scanner.feature.library.PdfScreen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class PageSwipeTest {
    @get:Rule val compose = createComposeRule()

    private val image = Bitmap.createBitmap(480, 640, Bitmap.Config.ARGB_8888)
    private val page
        get() = compose.onNodeWithContentDescription("Скан страницы")

    @Test
    fun editorSwipesOnePageAtATimeAndRespectsEnds() {
        val actions = mutableListOf<EditorAction>()
        val pages = List(3) { Page(PageId(), Crop.Full) }
        compose.setContent {
            var draft by remember { mutableStateOf(Draft(pages)) }
            MaterialTheme {
                Editor(
                    EditorState(draft = draft, ready = true, preview = image),
                    {
                        actions.add(it)
                        if (it is EditorAction.Select) draft = draft.copy(index = it.index)
                    },
                    {},
                    {},
                    {},
                )
            }
        }
        page.performTouchInput { swipeRight() }
        page.performTouchInput { swipeUp() }
        page.performTouchInput { swipe(center, center + Offset(-20f, 0f)) }
        compose.onNodeWithText("1 из 3").assertIsDisplayed()
        page.performTouchInput { swipeLeft() }
        compose.onNodeWithText("2 из 3").assertIsDisplayed()
        page.performTouchInput { swipeLeft() }
        page.performTouchInput { swipeLeft() }
        compose.onNodeWithText("3 из 3").assertIsDisplayed()
        page.performTouchInput { swipeRight() }
        compose.onNodeWithText("2 из 3").assertIsDisplayed()
        compose.runOnIdle {
            assertEquals(listOf(1, 2, 1).map { EditorAction.Select(it) }, actions)
        }
    }

    @Test
    fun pdfKeepsZoomGesturesSeparateFromPageTurns() {
        val rendered = mutableListOf<Int>()
        val document = Document(DocumentId(), "Test", 0L, 2)
        compose.setContent {
            MaterialTheme {
                PdfScreen(
                    document,
                    { _, index, _ ->
                        rendered.add(index)
                        image
                    },
                    {},
                    {},
                    {},
                    {},
                )
            }
        }
        page.performTouchInput { doubleClick() }
        page.performTouchInput { swipeLeft() }
        compose.onNodeWithText("1 из 2").assertIsDisplayed()
        compose.onNodeWithContentDescription("Следующая страница").performClick()
        compose.onNodeWithText("2 из 2").assertIsDisplayed()
        page.performTouchInput { swipeRight() }
        compose.onNodeWithText("1 из 2").assertIsDisplayed()
        page.performTouchInput {
            val near = Offset(width * .08f, 0f)
            val far = Offset(width * .32f, 0f)
            pinch(center - near, center - far, center + near, center + far)
        }
        page.performTouchInput { swipeLeft() }
        compose.onNodeWithText("1 из 2").assertIsDisplayed()
        page.performTouchInput { doubleClick() }
        page.performTouchInput { swipeLeft() }
        compose.onNodeWithText("2 из 2").assertIsDisplayed()
        compose.runOnIdle { assertEquals(listOf(0, 1, 0, 1), rendered) }
    }
}
