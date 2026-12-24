package dev.scanner.pdf

import java.io.File
import java.io.OutputStream
import java.io.RandomAccessFile
import java.util.Locale
import kotlin.math.roundToInt

/** Single-pass PDF 1.4 writer. Keeps only object offsets, never previous pages, in memory. */
class JpegPdf private constructor(private val out: RandomAccessFile) {
    private val offsets = mutableMapOf<Int, Long>()
    private val pages = mutableListOf<Int>()

    private fun text(value: String) = out.writeBytes(value)

    private fun begin(id: Int) {
        offsets[id] = out.filePointer
        text("$id 0 obj\n")
    }

    fun add(width: Int, height: Int, jpeg: (OutputStream) -> Unit) {
        require(width > 0 && height > 0)
        val page = 3 + pages.size * 4
        val content = page + 1
        val image = page + 2
        val length = page + 3
        val scale = 842.0 / maxOf(width, height)
        val w = (width * scale).roundToInt().coerceAtLeast(1)
        val h = (height * scale).roundToInt().coerceAtLeast(1)
        begin(page)
        text(
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $w $h] " +
                "/Resources << /XObject << /Im $image 0 R >> >> /Contents $content 0 R >>\nendobj\n"
        )
        val paint = "q $w 0 0 $h 0 0 cm /Im Do Q\n"
        begin(content)
        text("<< /Length ${paint.length} >>\nstream\n${paint}endstream\nendobj\n")
        begin(image)
        text(
            "<< /Type /XObject /Subtype /Image /Width $width /Height $height " +
                "/ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length $length 0 R >>\nstream\n"
        )
        val start = out.filePointer
        jpeg(
            object : OutputStream() {
                override fun write(b: Int) = out.write(b)

                override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)
            }
        )
        val bytes = out.filePointer - start
        check(bytes > 0)
        text("\nendstream\nendobj\n")
        begin(length)
        text("$bytes\nendobj\n")
        pages.add(page)
    }

    private fun finish() {
        check(pages.isNotEmpty())
        begin(1)
        text("<< /Type /Catalog /Pages 2 0 R >>\nendobj\n")
        begin(2)
        val kids = pages.joinToString(" ") { "$it 0 R" }
        text("<< /Type /Pages /Count ${pages.size} /Kids [$kids] >>\nendobj\n")
        val start = out.filePointer
        val size = offsets.size + 1
        text("xref\n0 $size\n0000000000 65535 f \n")
        for (i in 1 until size) text(
            String.format(Locale.ROOT, "%010d 00000 n \n", offsets.getValue(i))
        )
        text("trailer\n<< /Size $size /Root 1 0 R >>\nstartxref\n$start\n%%EOF\n")
        out.fd.sync()
    }

    companion object {
        fun write(file: File, build: JpegPdf.() -> Unit) {
            RandomAccessFile(file, "rw").use {
                it.setLength(0)
                val pdf = JpegPdf(it)
                pdf.text("%PDF-1.4\n%âãÏÓ\n")
                pdf.build()
                pdf.finish()
            }
        }
    }
}
