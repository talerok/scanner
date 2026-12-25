package dev.scanner

import android.graphics.*
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.test.platform.app.InstrumentationRegistry
import dev.scanner.core.*
import dev.scanner.data.ScanStorage
import dev.scanner.engine.ArbDr
import dev.scanner.engine.DocQuadNet
import dev.scanner.engine.FseNet
import dev.scanner.engine.ScanEngine
import java.io.File
import kotlin.math.sin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ScanTest {
    private val app = InstrumentationRegistry.getInstrumentation().targetContext

    private fun isolated(test: suspend (File) -> Unit) = runBlocking {
        val root = File(app.cacheDir, "scan-test-${System.nanoTime()}").apply { mkdirs() }
        try {
            test(root)
        } finally {
            root.deleteRecursively()
        }
    }

    private fun storage(root: File) =
        ScanStorage(app, root, ScanEngine(ArbDr(app), DocQuadNet(app), FseNet(app)))

    @Test
    fun failedExportKeepsOriginalAndDraft() = isolated { root ->
        storage(root).use { repo ->
            val initial = repo.drafts.load()
            val page = Page(PageId(), Crop.Full)
            val source = File(root, "pages/${page.id}.photo")
            source.writeText("invalid JPEG")
            val draft = repo.drafts.commit(initial.append(page))
            val result = runCatching { repo.exportDocument(draft, "Damaged") {} }
            assertTrue(result.isFailure)
            assertTrue(File(root, "library").listFiles()!!.isEmpty())
            assertTrue(repo.documents.observe().first().isEmpty())
            assertEquals(draft, repo.drafts.load())
            assertTrue(source.isFile)
        }
    }

    @Test
    fun scanRestoreAndPublish() = isolated { root ->
        val draft =
            storage(root).use { repo ->
                val photo = File(root, "fixture.jpg")
                val bitmap = Bitmap.createBitmap(900, 1200, Bitmap.Config.ARGB_8888)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                with(Canvas(bitmap)) {
                    drawColor(Color.rgb(65, 48, 36))
                    paint.color = Color.WHITE
                    for (x in 78..822) {
                        val bow = 38f * sin((x - 78) * Math.PI / 744).toFloat()
                        drawRect(x.toFloat(), 51f + bow, x + 1f, 1091f + bow, paint)
                    }
                    paint.color = Color.BLACK
                    paint.textSize = 23f
                    for (row in 0..28) for (column in 0..5) {
                        val x = 109f + 112f * column
                        val y = 110f + 32 * row + 38 * sin((x - 78) * Math.PI / 744).toFloat()
                        drawText("Document", x, y, paint)
                    }
                }
                photo.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 98, it) }
                var current = repo.drafts.load()
                repo.importPages(current, List(2) { ImageInput { photo.inputStream() } }) {
                    snapshot,
                    _ ->
                    current = snapshot
                }
                val one = current.pages.first()
                assertEquals(Crop.Auto, one.crop)
                val auto = requireNotNull(repo.pageImages.original(one).auto)
                val top = auto.boundary(auto.corners)!![15]
                assertTrue(top.y - (auto.corners.a.y + auto.corners.b.y) / 2 > .005f)
                val two =
                    current.pages.last().rotated().copy(filter = Filter.MONO, crop = Crop.Full)
                repo.drafts.commit(current.replace(two))
            }
        storage(root).use { repo ->
            assertEquals(draft, repo.drafts.load())
            val publication = repo.exportDocument(draft, "Test") {}
            assertEquals(repo.drafts.load(), publication.draft)
            val doc = publication.document
            assertEquals(listOf(doc), repo.documents.observe().first())
            assertTrue(repo.drafts.load().pages.isEmpty())
            PdfRenderer(
                    ParcelFileDescriptor.open(repo.pdf(doc), ParcelFileDescriptor.MODE_READ_ONLY)
                )
                .use { pdf ->
                    assertEquals(2, pdf.pageCount)
                    pdf.openPage(0).use { assertTrue(it.height > it.width) }
                    pdf.openPage(1).use { assertTrue(it.height < it.width) }
                }
            val cover = repo.pdfImages.renderPdf(doc, 0, 480)
            val pixels = IntArray(cover.width * cover.height)
            cover.getPixels(pixels, 0, cover.width, 0, 0, cover.width, cover.height)
            assertTrue(pixels.count { Color.red(it) < 120 } > 1000)
            repo.documents.delete(doc)
            assertFalse(repo.pdf(doc).exists())
        }
    }

    @Test
    fun staleWriterCannotDeleteNewPages() = isolated { root ->
        storage(root).use { repo ->
            val a = repo.drafts.load()
            val b = repo.drafts.load()
            val page = Page(PageId(), Crop.Full)
            val file = File(root, "pages/${page.id}.photo").apply { writeText("keep") }
            val saved = repo.drafts.commit(a.append(page))
            val error = runCatching {
                repo.drafts.commit(b.append(Page(PageId(), Crop.Full)))
            }
                .exceptionOrNull()
            assertTrue(error is ScanFailure.Conflict)
            assertEquals("keep", file.readText())
            assertEquals(saved, repo.drafts.load())
        }
    }

    @Test
    fun preservesTransparentSignatureAndSurvivesTruncatedGrid() = isolated { root ->
        val engine = ScanEngine({ null }, DocQuadNet(app), shadows = FseNet(app))
        ScanStorage(app, root, engine).use { repo ->
            val draft = repo.drafts.load()
            val page = Page(PageId(), Crop.Auto)
            val input = File(root, "pages/${page.id}.photo")
            val bitmap = Bitmap.createBitmap(320, 320, Bitmap.Config.ARGB_8888)
            Canvas(bitmap).drawRect(150f, 40f, 171f, 280f, Paint().apply { color = Color.BLACK })
            input.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val grid = File(root, "pages/${page.id}.grid")
            grid.writeBytes(byteArrayOf(1, 2))
            val saved = repo.drafts.commit(draft.append(page))
            assertNull(repo.pageImages.original(page).auto)
            for (filter in Filter.entries) {
                val result = repo.pageImages.preview(page.copy(filter = filter))
                assertEquals(Color.WHITE, result.getPixel(0, 0))
                assertEquals(Color.BLACK, result.getPixel(160, 160))
            }
            val doc = repo.exportDocument(saved, "Signature") {}.document
            assertTrue(repo.pdf(doc).length() > 0)
        }
    }

    @Test
    fun importsLegacyCatalogOnceAndRecoversOrphan() = isolated { root ->
        val p = PageId()
        val d = DocumentId()
        val orphan = DocumentId()
        File(root, "catalog.json")
            .writeText(
                """
            {"version":1,"index":0,
             "pages":[{"id":"$p","turns":2,"filter":"MONO","crop":"manual","points":[0,0,1,0,1,1,0,1]}],
             "documents":[{"id":"$d","name":"Счёт","created":42,"count":3}]}
        """
                    .trimIndent()
            )
        File(root, "pending").mkdirs()
        File(root, "library").mkdirs()
        File(root, "pending/$orphan.document").createNewFile()
        val part = File(root, "library/$orphan.part").apply { writeText("incomplete") }
        val original = File(root, "library/$d.pdf").apply { writeText("untouched") }
        val desired = Page(p, Crop.Manual(Quad.Full), Filter.MONO, 2)
        repeat(2) {
            storage(root).use { repo ->
                assertEquals(desired, repo.drafts.load().current)
                assertEquals(Document(d, "Счёт", 42, 3), repo.documents.observe().first().single())
                assertEquals("untouched", original.readText())
                assertFalse(part.exists())
            }
        }
    }
}
