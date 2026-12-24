package dev.scanner.core

import java.util.UUID

@JvmInline
value class PageId(val value: UUID = UUID.randomUUID()) {
    override fun toString() = value.toString()
}

@JvmInline
value class DocumentId(val value: UUID = UUID.randomUUID()) {
    override fun toString() = value.toString()
}

enum class Filter {
    ORIGINAL,
    PAPER,
    SHADOW,
    MONO,
}

sealed interface Crop {
    data object Auto : Crop

    data object Full : Crop

    data class Manual(val quad: Quad, val preserveCurves: Boolean = false) : Crop {
        init {
            require(quad.valid)
        }
    }
}

data class Page(
    val id: PageId,
    val crop: Crop,
    val filter: Filter = Filter.PAPER,
    val turns: Int = 0,
) {
    init {
        require(turns in 0..3)
    }

    fun rotated() = copy(turns = (turns + 1) % 4)
}

/** The repository advances the revision on commit, including after publishing an empty draft. */
data class Draft(val pages: List<Page> = emptyList(), val index: Int = 0, val revision: Long = 0L) {
    init {
        require(index in 0..pages.lastIndex.coerceAtLeast(0))
        require(pages.distinctBy(Page::id).size == pages.size)
    }

    val current
        get() = pages.getOrNull(index)

    fun append(page: Page) = copy(pages = pages + page, index = pages.size)

    fun replace(page: Page): Draft {
        require(page.id == current?.id)
        return copy(pages = pages.toMutableList().apply { set(index, page) })
    }

    fun remove(): Draft {
        val remaining = pages.toMutableList().apply { removeAt(index) }
        return copy(
            pages = remaining,
            index = index.coerceAtMost(remaining.lastIndex).coerceAtLeast(0),
        )
    }

    fun move(to: Int): Draft {
        val reordered = pages.toMutableList().apply { add(to, removeAt(index)) }
        return copy(pages = reordered, index = to)
    }

    fun cleared() = copy(pages = emptyList(), index = 0)
}

data class Document(val id: DocumentId, val name: String, val createdAt: Long, val pageCount: Int)
