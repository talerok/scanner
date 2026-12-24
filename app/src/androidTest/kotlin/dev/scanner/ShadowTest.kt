package dev.scanner

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.platform.app.InstrumentationRegistry
import dev.scanner.core.Crop
import dev.scanner.core.Filter
import dev.scanner.core.Page
import dev.scanner.core.PageId
import dev.scanner.core.ScanFailure
import dev.scanner.data.ScanStorage
import dev.scanner.engine.DocQuadNet
import dev.scanner.engine.FseNet
import dev.scanner.engine.ScanEngine
import java.io.File
import kotlin.math.abs
import kotlin.math.exp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ShadowTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun correctsShadedPaperAndKeepsTheFilterThroughPdfExport() = runBlocking {
        val root = File(app.cacheDir, "shadow-${System.nanoTime()}").apply { mkdirs() }
        val model = FseNet(app)
        var calls = 0
        val engine =
            ScanEngine({ null }, DocQuadNet(app)) { input ->
                calls++
                model.restore(input)
            }
        try {
            val page = Page(PageId(), Crop.Full, Filter.SHADOW)
            val source = File(root, "pages/${page.id}.photo")
            val original = sample()
            ScanStorage(app, root, engine).use { repo ->
                val empty = repo.drafts.load()
                source.outputStream().use { original.compress(Bitmap.CompressFormat.PNG, 100, it) }
                repo.drafts.commit(empty.append(page))
            }
            ScanStorage(app, root, engine).use { repo ->
                val draft = repo.drafts.load()
                assertEquals(page, draft.current)
                val image = repo.pageImages.preview(page)
                val before = gap(original)
                val after = gap(image)
                android.util.Log.i("ShadowTest", "Background gap: $before -> $after")
                assertTrue("Background gap: $before -> $after", after < before * .80)
                assertEquals(Color.BLACK, image.getPixel(180, 640))
                assertTrue(
                    Color.red(image.getPixel(760, 120)) > Color.green(image.getPixel(760, 120)) + 70
                )
                val doc = repo.exportDocument(draft, "FSENet") {}.document
                val pdf = repo.pdfImages.renderPdf(doc, 0, 1280)
                assertTrue(gap(pdf) < before * .85)
                assertEquals(1, calls)
            }
        } finally {
            root.deleteRecursively()
        }
        Unit
    }

    @Test
    fun unavailableNetworkLeavesDraftEditableAndAllowsAnotherFilter() = runBlocking {
        val root = File(app.cacheDir, "shadow-failed-${System.nanoTime()}").apply { mkdirs() }
        try {
            val engine = ScanEngine({ null }, DocQuadNet(app)) { error("Unavailable") }
            ScanStorage(app, root, engine).use { repo ->
                val initial = repo.drafts.load()
                val page = Page(PageId(), Crop.Full, Filter.SHADOW)
                val source = File(root, "pages/${page.id}.photo")
                source.outputStream().use { sample().compress(Bitmap.CompressFormat.PNG, 100, it) }
                val draft = repo.drafts.commit(initial.append(page))
                val error = runCatching { repo.exportDocument(draft, "Test") {} }.exceptionOrNull()
                assertTrue(error is ScanFailure.Shadow)
                assertEquals(draft, repo.drafts.load())
                assertTrue(source.isFile)
                assertEquals(960, repo.pageImages.preview(page.copy(filter = Filter.PAPER)).width)
            }
        } finally {
            root.deleteRecursively()
        }
        Unit
    }

    private fun gap(image: Bitmap): Int {
        fun shade(x: Float) =
            Color.green(image.getPixel((image.width * x).toInt(), image.height / 2))
        return abs(shade(.06f) - shade(.94f))
    }

    private fun sample(): Bitmap {
        val image = Bitmap.createBitmap(960, 1280, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        with(Canvas(image)) {
            for (x in 0 until width) {
                val gray = (227 - 88 / (1 + exp((x - 433) / 58.0))).toInt()
                paint.color = Color.rgb(gray, gray, gray)
                drawRect(x.toFloat(), 0f, x + 1f, height.toFloat(), paint)
            }
            paint.textSize = 21f
            paint.color = Color.DKGRAY
            for (i in 0..30) drawText(
                "Document 1234    Document 1234    Document 1234    Document 1234",
                125f,
                180f + 32 * i,
                paint,
            )
            paint.color = Color.BLACK
            drawRect(180f, 620f, 181f, 700f, paint)
            paint.color = Color.rgb(170, 35, 44)
            drawRect(700f, 86f, 800f, 143f, paint)
        }
        return image
    }
}
