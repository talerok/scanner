package dev.scanner.engine

import android.util.AtomicFile
import dev.scanner.core.Point
import dev.scanner.imaging.Mesh
import java.io.*
import java.util.zip.CRC32

/** Also reads Scanner 1.0 files that only stored dimensions and points. */
internal object GridCache {
    private const val VERSION = -2

    fun read(file: File): Mesh? {
        if (file.length() !in 8L..(128 * 128 * 8 + 24).toLong()) return null
        return try {
            DataInputStream(file.inputStream().buffered()).use { input ->
                val first = input.readInt()
                val cols = if (first == VERSION) input.readInt() else first
                val rows = input.readInt()
                if (cols !in 2..128 || rows !in 2..128) return null
                val bytes = ByteArray(cols * rows * 8)
                input.readFully(bytes)
                if (first == VERSION && input.readLong() != checksum(bytes)) return null
                if (input.read() != -1) return null
                val data = DataInputStream(bytes.inputStream())
                Mesh(cols, rows, List(cols * rows) { Point(data.readFloat(), data.readFloat()) })
                    .takeIf(Mesh::plausible)
            }
        } catch (_: IOException) {
            null
        }
    }

    fun write(file: File, mesh: Mesh) {
        val bytes =
            ByteArrayOutputStream()
                .apply {
                    val out = DataOutputStream(this)
                    for (y in 0 until mesh.rows) for (x in 0 until mesh.columns) {
                        out.writeFloat(mesh[x, y].x)
                        out.writeFloat(mesh[x, y].y)
                    }
                }
                .toByteArray()
        val target = AtomicFile(file)
        val stream = target.startWrite()
        try {
            val out = DataOutputStream(stream)
            out.writeInt(VERSION)
            out.writeInt(mesh.columns)
            out.writeInt(mesh.rows)
            out.write(bytes)
            out.writeLong(checksum(bytes))
            target.finishWrite(stream)
        } catch (e: Exception) {
            target.failWrite(stream)
            throw e
        }
    }

    private fun checksum(bytes: ByteArray) = CRC32().apply { update(bytes) }.value
}
