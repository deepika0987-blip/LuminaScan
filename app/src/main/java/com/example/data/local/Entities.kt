package com.example.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.domain.model.DocumentSourceType
import com.example.domain.model.OcrEngineMode

@Entity(tableName = "documents")
data class DocumentEntity(
    @PrimaryKey val id: String,
    val title: String,
    val sourceType: String,
    val pageCount: Int,
    val processedPages: Int,
    val detectedLanguage: String,
    val engineUsed: String,
    val averageConfidence: Float,
    val verifiedWordCount: Int,
    val lowConfidenceCount: Int,
    val errorWordCount: Int,
    val unreadableWordCount: Int,
    val lastReadPageIndex: Int = 0,
    val lastReadSentenceIndex: Int = 0,
    val thumbnailPath: String? = null,
    val pdfFilePath: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val isProcessingComplete: Boolean = true
)

@Entity(
    tableName = "document_pages",
    foreignKeys = [
        ForeignKey(
            entity = DocumentEntity::class,
            parentColumns = ["id"],
            childColumns = ["documentId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("documentId")]
)
data class DocumentPageEntity(
    @PrimaryKey val id: String, // "${documentId}_p${pageIndex}"
    val documentId: String,
    val pageIndex: Int,
    val originalImagePath: String,
    val enhancedImagePath: String,
    val width: Int,
    val height: Int,
    val isSelectablePdfText: Boolean,
    val detectedLanguage: String,
    val qualityMetricsJson: String,
    val linesJson: String,
    val fullText: String
)

@Entity(tableName = "language_packs")
data class LanguagePackEntity(
    @PrimaryKey val code: String,
    val displayName: String,
    val nativeName: String,
    val scriptFamily: String,
    val sizeMb: Int,
    val isBundled: Boolean,
    val isDownloaded: Boolean,
    val downloadProgress: Int,
    val ttsSupported: Boolean
)
