package dev.scanner.data

import android.util.AtomicFile
import dev.scanner.core.*
import java.io.File
import java.io.FileNotFoundException
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

internal data class Catalog(val draft: Draft = Draft(), val documents: List<Document> = emptyList())

/** Read-only adapter for catalogs created by Scanner 1.0. */
internal class LegacyCatalog(root: File) {
    private val file = AtomicFile(File(root, "catalog.json"))

    fun read(): Catalog {
        val json =
            try {
                JSONObject(file.readFully().decodeToString())
            } catch (_: FileNotFoundException) {
                check(!file.baseFile.exists())
                return Catalog()
            }
        check(json.getInt("version") == 1)
        val pages =
            json.getJSONArray("pages").objects { page ->
                val crop =
                    when (page.getString("crop")) {
                        "auto" -> Crop.Auto
                        "full" -> Crop.Full
                        "manual" -> {
                            val p = page.getJSONArray("points")
                            fun point(i: Int) =
                                Point(p.getDouble(i).toFloat(), p.getDouble(i + 1).toFloat())
                            Crop.Manual(Quad(point(0), point(2), point(4), point(6)))
                        }
                        else -> error("Unknown crop")
                    }
                Page(
                    PageId(page.uuid()),
                    crop,
                    Filter.valueOf(page.getString("filter")),
                    page.getInt("turns"),
                )
            }
        val docs =
            json.getJSONArray("documents").objects {
                Document(
                    DocumentId(it.uuid()),
                    it.getString("name"),
                    it.getLong("created"),
                    it.getInt("count"),
                )
            }
        return Catalog(Draft(pages, json.getInt("index")), docs)
    }

    private fun JSONObject.uuid(): UUID = UUID.fromString(getString("id"))

    private fun <T> JSONArray.objects(read: (JSONObject) -> T) =
        List(length()) { read(getJSONObject(it)) }
}
