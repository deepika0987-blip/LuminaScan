package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DocumentDao {
    @Query("SELECT * FROM documents ORDER BY updatedAt DESC")
    fun observeAllDocuments(): Flow<List<DocumentEntity>>

    @Query("SELECT * FROM documents WHERE id = :docId LIMIT 1")
    fun observeDocument(docId: String): Flow<DocumentEntity?>

    @Query("SELECT * FROM documents WHERE id = :docId LIMIT 1")
    suspend fun getDocumentById(docId: String): DocumentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDocument(document: DocumentEntity)

    @Query("UPDATE documents SET lastReadPageIndex = :pageIndex, lastReadSentenceIndex = :sentenceIndex, updatedAt = :updatedAt WHERE id = :docId")
    suspend fun updateReadingPosition(
        docId: String,
        pageIndex: Int,
        sentenceIndex: Int,
        updatedAt: Long = System.currentTimeMillis()
    )

    @Query("DELETE FROM documents WHERE id = :docId")
    suspend fun deleteDocument(docId: String)

    @Query("SELECT * FROM document_pages WHERE documentId = :docId ORDER BY pageIndex ASC")
    fun observePagesForDocument(docId: String): Flow<List<DocumentPageEntity>>

    @Query("SELECT * FROM document_pages WHERE documentId = :docId ORDER BY pageIndex ASC")
    suspend fun getPagesForDocument(docId: String): List<DocumentPageEntity>

    @Query("SELECT * FROM document_pages ORDER BY documentId, pageIndex ASC")
    suspend fun getAllPagesOnce(): List<DocumentPageEntity>

    @Query("SELECT * FROM document_pages WHERE documentId = :docId AND pageIndex = :pageIndex LIMIT 1")
    suspend fun getPage(docId: String, pageIndex: Int): DocumentPageEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPage(page: DocumentPageEntity)

    @Query("SELECT * FROM language_packs ORDER BY isBundled DESC, isDownloaded DESC, displayName ASC")
    fun observeLanguagePacks(): Flow<List<LanguagePackEntity>>

    @Query("SELECT * FROM language_packs")
    suspend fun getLanguagePacksOnce(): List<LanguagePackEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLanguagePacks(packs: List<LanguagePackEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLanguagePack(pack: LanguagePackEntity)
}
