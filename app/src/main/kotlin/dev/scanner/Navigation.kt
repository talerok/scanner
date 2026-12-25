package dev.scanner

import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import dev.scanner.core.DocumentId
import java.util.UUID

sealed interface Route {
    data object Library : Route

    data object Search : Route

    data object Editor : Route

    data object Camera : Route

    data class Viewer(val id: DocumentId) : Route
}

@Stable
class Navigation private constructor(initial: List<Route>) {
    constructor() : this(listOf(Route.Library))

    private var stack by mutableStateOf(initial)
    val current
        get() = stack.last()

    fun back() {
        if (stack.size > 1) stack = stack.dropLast(1)
    }

    fun camera() {
        stack = stack + Route.Camera
    }

    fun editor() {
        stack = listOf(Route.Library, Route.Editor)
    }

    fun search() {
        stack = listOf(Route.Library, Route.Search)
    }

    fun viewer(id: DocumentId) {
        val parent = if (current == Route.Search) stack else listOf(Route.Library)
        stack = parent + Route.Viewer(id)
    }

    companion object {
        val saver =
            listSaver<Navigation, String>(
                save = { nav ->
                    nav.stack.map {
                        when (it) {
                            Route.Library -> "library"
                            Route.Search -> "search"
                            Route.Editor -> "editor"
                            Route.Camera -> "camera"
                            is Route.Viewer -> it.id.toString()
                        }
                    }
                },
                restore = { entries ->
                    Navigation(
                        entries.map {
                            when (it) {
                                "library" -> Route.Library
                                "search" -> Route.Search
                                "editor" -> Route.Editor
                                "camera" -> Route.Camera
                                else -> Route.Viewer(DocumentId(UUID.fromString(it)))
                            }
                        }
                    )
                },
            )
    }
}
