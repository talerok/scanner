package dev.scanner.data

import androidx.room.*
import dev.scanner.core.*
import java.util.UUID
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "draft")
internal data class DraftRow(@PrimaryKey val id: Int = 1, val revision: Long, val selected: Int)

@Entity(tableName = "pages")
internal data class PageRow(
    @PrimaryKey val id: String,
    val position: Int,
    val turns: Int,
    val filter: String,
    val automatic: Boolean,
    val corners: String?,
) {
    fun page(): Page {
        val crop =
            when {
                corners != null -> {
                    val p = corners.split(',').map(String::toFloat)
                    fun point(i: Int) = Point(p[i], p[i + 1])
                    Crop.Manual(Quad(point(0), point(2), point(4), point(6)), automatic)
                }
                automatic -> Crop.Auto
                else -> Crop.Full
            }
        return Page(PageId(UUID.fromString(id)), crop, Filter.valueOf(filter), turns)
    }

    companion object {
        fun from(position: Int, page: Page): PageRow {
            val manual = page.crop as? Crop.Manual
            return PageRow(
                page.id.toString(),
                position,
                page.turns,
                page.filter.name,
                page.crop == Crop.Auto || manual?.preserveCurves == true,
                manual?.quad?.corners?.joinToString(",") { "${it.x},${it.y}" },
            )
        }
    }
}

@Entity(tableName = "documents")
internal data class DocumentRow(
    @PrimaryKey val id: String,
    val title: String,
    val created: Long,
    val pages: Int,
) {
    fun document() = Document(DocumentId(UUID.fromString(id)), title, created, pages)

    companion object {
        fun from(doc: Document) =
            DocumentRow(doc.id.toString(), doc.name, doc.createdAt, doc.pageCount)
    }
}

/** Persist cleanup intent in the same transaction as the change of ownership. */
@Entity(tableName = "cleanup", primaryKeys = ["id", "kind"])
internal data class CleanupRow(val id: String, val kind: String)

@Dao
internal interface CatalogDao {
    @Query("SELECT * FROM draft WHERE id = 1") suspend fun header(): DraftRow?

    @Insert suspend fun initialize(row: DraftRow)

    @Query(
        "UPDATE draft SET selected = :selected, revision = revision + 1 WHERE id = 1 AND revision = :expected"
    )
    suspend fun advance(expected: Long, selected: Int): Int

    @Query("SELECT * FROM pages ORDER BY position") suspend fun pages(): List<PageRow>

    @Upsert suspend fun putPages(rows: List<PageRow>)

    @Delete suspend fun removePages(rows: List<PageRow>)

    @Insert suspend fun insertDocuments(rows: List<DocumentRow>)

    @Query("SELECT * FROM documents ORDER BY created DESC, rowid DESC")
    fun observeDocuments(): Flow<List<DocumentRow>>

    @Query("SELECT EXISTS(SELECT 1 FROM documents WHERE id = :id)")
    suspend fun published(id: String): Boolean

    @Query("DELETE FROM documents WHERE id = :id") suspend fun removeDocument(id: String): Int

    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun schedule(rows: List<CleanupRow>)

    @Query("SELECT * FROM cleanup") suspend fun pending(): List<CleanupRow>

    @Delete suspend fun finish(row: CleanupRow)
}

@Database(
    entities = [DraftRow::class, PageRow::class, DocumentRow::class, CleanupRow::class],
    version = 1,
    exportSchema = true,
)
internal abstract class ScanDatabase : RoomDatabase() {
    abstract fun catalog(): CatalogDao
}
