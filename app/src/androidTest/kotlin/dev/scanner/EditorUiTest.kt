package dev.scanner

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createComposeRule
import dev.scanner.core.*
import dev.scanner.feature.editor.*
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class EditorUiTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun editorEmitsActionsAndConfirmsDeletion() {
        val actions = mutableListOf<EditorAction>()
        val draft = Draft().append(Page(PageId(), Crop.Full))
        compose.setContent {
            MaterialTheme {
                Editor(EditorState(draft = draft, ready = true), { actions.add(it) }, {}, {}, {})
            }
        }
        compose.onNodeWithText("Повернуть").performClick()
        compose.onNodeWithText("Фильтр").performClick()
        compose.onNodeWithText("Убрать тени").performClick()
        compose.onNodeWithText("Фильтр").performClick()
        compose.onNodeWithText("Чёрно-белый").performClick()
        compose.onNodeWithContentDescription("Удалить страницу").performClick()
        compose.onNodeWithText("Отмена").performClick()
        compose.runOnIdle {
            assertEquals(
                listOf(
                    EditorAction.Rotate,
                    EditorAction.SetFilter(Filter.SHADOW),
                    EditorAction.SetFilter(Filter.MONO),
                ),
                actions,
            )
        }
    }
}
