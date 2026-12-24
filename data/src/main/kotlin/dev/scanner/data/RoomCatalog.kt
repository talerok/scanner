package dev.scanner.data

import android.database.sqlite.SQLiteException
import android.util.Log
import androidx.room.withTransaction
import dev.scanner.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class RoomCatalog(
    private val db: ScanDatabase,
    private val files: ScanFiles,
    private val io: CoroutineDispatcher,
) : DraftRepository, DocumentRepository {
    private val dao = db.catalog()
    private val initLock = Mutex()
    private val cleanupLock = Mutex()
    private var initialized = false

    private suspend fun initialize() = initLock.withLock {
        if (initialized) return@withLock
        withContext(io) {
            files.prepare()
            if (dao.header() == null) {
                val legacy = LegacyCatalog(files.root).read()
                db.withTransaction {
                    if (dao.header() == null) {
                        dao.initialize(DraftRow(revision = 0, selected = legacy.draft.index))
                        dao.putPages(legacy.draft.pages.mapIndexed(PageRow::from))
                        dao.insertDocuments(legacy.documents.map(DocumentRow::from))
                    }
                }
            }
            files.finishMigration()
            files.recover(dao)
            collectGarbage()
        }
        initialized = true
    }

    override fun observe(): Flow<List<Document>> = flow {
        initialize()
        emitAll(dao.observeDocuments().map { rows -> rows.map(DocumentRow::document) })
    }

    override suspend fun load(): Draft {
        initialize()
        return db.withTransaction {
            val header = requireNotNull(dao.header())
            Draft(dao.pages().map(PageRow::page), header.selected, header.revision)
        }
    }

    override suspend fun commit(change: Draft): Draft = update(change, null)

    suspend fun publish(expected: Draft, document: Document) = update(expected, document)

    private suspend fun update(change: Draft, document: Document?): Draft {
        initialize()
        val updated = if (document == null) change else change.cleared()
        db.withTransaction {
            if (dao.advance(change.revision, updated.index) != 1) throw ScanFailure.Conflict()
            val old = dao.pages().associateBy(PageRow::id)
            if (document != null) {
                check(change.pages.mapIndexed(PageRow::from) == old.values.toList())
                dao.insertDocuments(listOf(DocumentRow.from(document)))
            }
            val rows = updated.pages.mapIndexed(PageRow::from)
            val removed = (old - rows.map(PageRow::id).toSet()).values.toList()
            if (removed.isNotEmpty()) {
                dao.removePages(removed)
                dao.schedule(removed.map { CleanupRow(it.id, "page") })
            }
            val changes = rows.filter { old[it.id] != it }
            if (changes.isNotEmpty()) dao.putPages(changes)
        }
        collectGarbage()
        return updated.copy(revision = updated.revision + 1)
    }

    override suspend fun delete(document: Document) {
        initialize()
        db.withTransaction {
            val id = document.id.toString()
            if (dao.removeDocument(id) == 1) dao.schedule(listOf(CleanupRow(id, "document")))
        }
        collectGarbage()
    }

    suspend fun published(doc: Document) = dao.published(doc.id.toString())

    private suspend fun collectGarbage() = cleanupLock.withLock {
        withContext(io) {
            // The edit has already committed. Leave pending rows for the next startup
            // if reclaiming disk space fails instead of reporting a failed edit.
            try {
                for (row in dao.pending()) {
                    if (files.remove(row)) dao.finish(row)
                }
            } catch (e: SQLiteException) {
                Log.w("Scanner", "Deferred file cleanup", e)
            }
        }
    }
}
