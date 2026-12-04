package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.test.core.app.ApplicationProvider
import com.example.domain.model.BlockType
import com.example.domain.model.DocumentPageData
import com.example.domain.model.DocumentQualityMetrics
import com.example.domain.model.DocumentSourceType
import com.example.domain.model.DocumentSummary
import com.example.domain.model.NormalizedRect
import com.example.domain.model.OcrEngineMode
import com.example.domain.model.OcrLine
import com.example.domain.model.WordToken
import com.example.domain.model.WordVerificationStatus
import com.example.engine.analysis.DocumentAnalysisAndSearchEngine
import com.example.engine.analysis.SearchMatchMode
import com.example.engine.enhancement.ImageEnhancementEngine
import com.example.engine.ocr.LocalOcrEngine
import com.example.engine.ocr.RawOcrLine
import com.example.engine.ocr.RawOcrWord
import com.example.engine.pdf.DocumentExporter
import com.example.engine.pdf.ExportFormat
import com.example.engine.tts.VoiceReaderController
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.zip.ZipFile

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LuminaScanPipelineTest {

    @Test
    fun `image enhancement detects faded low-res scan and preserves original`() = runTest {
        val original = Bitmap.createBitmap(480, 640, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(original)
        canvas.drawColor(Color.rgb(205, 200, 195))
        val paint = Paint().apply {
            color = Color.rgb(150, 148, 145)
            textSize = 26f
        }
        canvas.drawText("Faded Document Sample", 30f, 120f, paint)

        val engine = ImageEnhancementEngine()
        val result = engine.analyzeAndEnhance(original)

        assertNotSame(original, result.enhancedBitmap)
        assertTrue(result.metrics.isLowRes)
        assertTrue(result.metrics.isFaded)
        assertTrue(result.metrics.appliedEnhancements.any { it.contains("Upscale") })
        assertTrue(result.enhancedBitmap.width > original.width)
        original.recycle()
        result.enhancedBitmap.recycle()
    }

    @Test
    fun `ai turbo speed mode uses fast-path on clean high-resolution scan`() = runTest {
        val w = 1100
        val h = 1500
        val clean = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val rowWhite = IntArray(w) { Color.WHITE }
        val rowText = IntArray(w) { x -> if (x in 80..950) Color.BLACK else Color.WHITE }
        for (y in 0 until h) {
            val isTextBand = (y % 120) in 20..44
            clean.setPixels(if (isTextBand) rowText else rowWhite, 0, w, 0, y, w, 1)
        }

        val engine = ImageEnhancementEngine()
        val result = engine.analyzeAndEnhance(clean, com.example.domain.model.SpeedOptimizationMode.AI_TURBO)

        assertTrue(
            "Expected AI Fast-Path in ${result.metrics}",
            result.metrics.appliedEnhancements.any { it.contains("Fast-Path") }
        )
        clean.recycle()
        result.enhancedBitmap.recycle()
    }

    @Test
    fun `multi-column reading order sorts left column before right column and flags duplicates`() {
        val engine = LocalOcrEngine()
        val raw = listOf(
            RawOcrLine("RIGHT COL ONE", 0.9f, NormalizedRect(0.55f, 0.12f, 0.92f, 0.16f), listOf(RawOcrWord("RIGHT", 0.9f, NormalizedRect(0.55f, 0.12f, 0.7f, 0.16f)))),
            RawOcrLine("LEFT COL ONE", 0.95f, NormalizedRect(0.06f, 0.12f, 0.44f, 0.16f), listOf(RawOcrWord("LEFT", 0.95f, NormalizedRect(0.06f, 0.12f, 0.2f, 0.16f)))),
            RawOcrLine("LEFT COL TWO", 0.94f, NormalizedRect(0.06f, 0.20f, 0.44f, 0.24f), listOf(RawOcrWord("LEFT2", 0.94f, NormalizedRect(0.06f, 0.20f, 0.2f, 0.24f)))),
            RawOcrLine("LEFT COL THREE", 0.94f, NormalizedRect(0.06f, 0.28f, 0.44f, 0.32f), listOf(RawOcrWord("LEFT3", 0.94f, NormalizedRect(0.06f, 0.28f, 0.2f, 0.32f)))),
            RawOcrLine("RIGHT COL TWO", 0.9f, NormalizedRect(0.55f, 0.20f, 0.92f, 0.24f), listOf(RawOcrWord("RIGHT2", 0.9f, NormalizedRect(0.55f, 0.20f, 0.7f, 0.24f)))),
            RawOcrLine("RIGHT COL THREE", 0.9f, NormalizedRect(0.55f, 0.28f, 0.92f, 0.32f), listOf(RawOcrWord("RIGHT3", 0.9f, NormalizedRect(0.55f, 0.28f, 0.7f, 0.32f)))),
            RawOcrLine("RIGHT COL THREE", 0.9f, NormalizedRect(0.55f, 0.36f, 0.92f, 0.40f), listOf(RawOcrWord("RIGHT3", 0.9f, NormalizedRect(0.55f, 0.36f, 0.7f, 0.40f))))
        )

        val structured = engine.structureLinesIntoReadingOrder(0, raw)
        assertTrue(structured[0].rawText.startsWith("LEFT COL"))
        assertTrue(structured[2].rawText.startsWith("LEFT COL"))
        assertTrue(structured[3].rawText.startsWith("RIGHT COL"))
        assertTrue(structured.last().isDuplicateSuspected)
    }

    @Test
    fun `tts sentence builder splits Hindi danda and preserves unclear marker`() {
        val page = DocumentPageData(
            pageIndex = 0,
            originalImagePath = "",
            enhancedImagePath = "",
            width = 1000,
            height = 1400,
            isSelectablePdfText = false,
            detectedLanguage = "hi-en",
            qualityMetrics = DocumentQualityMetrics(1f, 1f, 0f, 0f, 0f, 1000, 1400, "Clean", false, false, false, false, false, emptyList()),
            lines = listOf(
                OcrLine(
                    id = "p0_l0", pageIndex = 0, lineIndex = 0, blockIndex = 0, blockType = BlockType.HEADING,
                    columnIndex = 0, rawText = "Introduction", displayText = "Introduction",
                    boundingBox = NormalizedRect(0.1f, 0.1f, 0.4f, 0.15f),
                    words = listOf(WordToken("w0", 0, 0, 0, "Introduction", "Introduction", null, 0.98f, WordVerificationStatus.VERIFIED, null, NormalizedRect(0.1f, 0.1f, 0.4f, 0.15f))),
                    confidence = 0.98f
                ),
                OcrLine(
                    id = "p0_l1", pageIndex = 0, lineIndex = 1, blockIndex = 1, blockType = BlockType.PARAGRAPH,
                    columnIndex = 0, rawText = "यह परीक्षण है। [Unclear Text] end.", displayText = "यह परीक्षण है। [Unclear Text] end.",
                    boundingBox = NormalizedRect(0.1f, 0.2f, 0.8f, 0.25f),
                    words = listOf(
                        WordToken("w1", 0, 1, 0, "यह", "यह", null, 0.95f, WordVerificationStatus.VERIFIED, null, NormalizedRect(0.1f, 0.2f, 0.2f, 0.25f)),
                        WordToken("w2", 0, 1, 1, "परीक्षण", "परीक्षण", null, 0.95f, WordVerificationStatus.VERIFIED, null, NormalizedRect(0.22f, 0.2f, 0.35f, 0.25f)),
                        WordToken("w3", 0, 1, 2, "है।", "है।", null, 0.95f, WordVerificationStatus.VERIFIED, null, NormalizedRect(0.36f, 0.2f, 0.45f, 0.25f)),
                        WordToken("w4", 0, 1, 3, "[Unclear Text]", "???", null, 0.2f, WordVerificationStatus.UNREADABLE, "Blurry", NormalizedRect(0.46f, 0.2f, 0.6f, 0.25f), isUnclear = true),
                        WordToken("w5", 0, 1, 4, "end.", "end.", null, 0.95f, WordVerificationStatus.VERIFIED, null, NormalizedRect(0.62f, 0.2f, 0.7f, 0.25f))
                    ),
                    confidence = 0.8f
                )
            ),
            fullText = ""
        )

        val sentences = VoiceReaderController.buildSentences(page)
        assertEquals(3, sentences.size)
        assertTrue(sentences[0].isHeading)
        assertEquals("यह परीक्षण है।", sentences[1].text)
        assertEquals("unclear text end.", sentences[2].text)
        assertFalse(sentences[2].wordSpans.isEmpty())
    }

    @Test
    fun `exporter generates valid txt and ooxml docx files`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val exporter = DocumentExporter(context)
        val summary = DocumentSummary(
            id = "doc12345",
            title = "Test Contract",
            sourceType = DocumentSourceType.PDF_SELECTABLE,
            pageCount = 1,
            processedPages = 1,
            detectedLanguage = "en",
            engineUsed = OcrEngineMode.OFFLINE,
            averageConfidence = 0.96f,
            verifiedWordCount = 2,
            lowConfidenceCount = 0,
            errorWordCount = 0,
            unreadableWordCount = 0,
            lastReadPageIndex = 0,
            lastReadSentenceIndex = 0,
            thumbnailPath = null,
            pdfFilePath = null,
            createdAt = 1L,
            updatedAt = 1L,
            isProcessingComplete = true
        )
        val page = DocumentPageData(
            pageIndex = 0, originalImagePath = "", enhancedImagePath = "", width = 100, height = 100,
            isSelectablePdfText = true, detectedLanguage = "en",
            qualityMetrics = DocumentQualityMetrics(1f, 1f, 0f, 0f, 0f, 100, 100, "Clean", false, false, false, false, false, emptyList()),
            lines = listOf(
                OcrLine(
                    id = "l0", pageIndex = 0, lineIndex = 0, blockIndex = 0, blockType = BlockType.HEADING,
                    columnIndex = 0, rawText = "Clause 1", displayText = "Clause 1",
                    boundingBox = NormalizedRect(0.1f, 0.1f, 0.4f, 0.15f),
                    words = listOf(WordToken("w0", 0, 0, 0, "Clause", "Clause", null, 1f, WordVerificationStatus.VERIFIED, null, NormalizedRect(0.1f, 0.1f, 0.25f, 0.15f))),
                    confidence = 1f
                )
            ),
            fullText = "Clause 1"
        )

        val txtFile = exporter.exportToCacheFile(summary, listOf(page), ExportFormat.TXT)
        assertTrue(txtFile.exists())
        assertTrue(txtFile.readText().contains("## Clause 1"))

        val docxFile = exporter.exportToCacheFile(summary, listOf(page), ExportFormat.DOCX)
        assertTrue(docxFile.exists())
        ZipFile(docxFile).use { zip ->
            assertTrue(zip.getEntry("word/document.xml") != null)
            assertTrue(zip.getEntry("[Content_Types].xml") != null)
        }
    }

    @Test
    fun `document analyzer extracts entities, scores quality, and smart search matches fuzzy OCR typos`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = DocumentAnalysisAndSearchEngine(context)

        val summary = DocumentSummary(
            id = "inv1",
            title = "GST Invoice #402",
            sourceType = DocumentSourceType.CAMERA_SCAN,
            pageCount = 1,
            processedPages = 1,
            detectedLanguage = "en",
            engineUsed = OcrEngineMode.OFFLINE,
            averageConfidence = 0.91f,
            verifiedWordCount = 5,
            lowConfidenceCount = 1,
            errorWordCount = 0,
            unreadableWordCount = 0,
            lastReadPageIndex = 0,
            lastReadSentenceIndex = 0,
            thumbnailPath = null,
            pdfFilePath = null,
            createdAt = 1L,
            updatedAt = 1L,
            isProcessingComplete = true
        )

        val words = listOf(
            WordToken("w0", 0, 0, 0, "Inv0ice", "Inv0ice", "Invoice", 0.65f, WordVerificationStatus.LOW_CONFIDENCE, "Digit/letter", NormalizedRect(0.1f, 0.1f, 0.25f, 0.14f)),
            WordToken("w1", 0, 0, 1, "Total", "Total", null, 0.96f, WordVerificationStatus.VERIFIED, null, NormalizedRect(0.26f, 0.1f, 0.4f, 0.14f)),
            WordToken("w2", 0, 0, 2, "₹1,450.00", "₹1,450.00", null, 0.95f, WordVerificationStatus.VERIFIED, null, NormalizedRect(0.42f, 0.1f, 0.6f, 0.14f)),
            WordToken("w3", 0, 0, 3, "billing@acme.in", "billing@acme.in", null, 0.97f, WordVerificationStatus.VERIFIED, null, NormalizedRect(0.1f, 0.2f, 0.4f, 0.24f)),
            WordToken("w4", 0, 0, 4, "12/04/2026", "12/04/2026", null, 0.94f, WordVerificationStatus.VERIFIED, null, NormalizedRect(0.45f, 0.2f, 0.65f, 0.24f))
        )

        val page = DocumentPageData(
            pageIndex = 0,
            originalImagePath = "",
            enhancedImagePath = "",
            width = 1000,
            height = 1400,
            isSelectablePdfText = false,
            detectedLanguage = "en",
            qualityMetrics = DocumentQualityMetrics(0.8f, 0.85f, 0.1f, 0.1f, 0f, 1000, 1400, "Clean", false, false, false, false, false, emptyList()),
            lines = listOf(
                OcrLine(
                    id = "l0", pageIndex = 0, lineIndex = 0, blockIndex = 0, blockType = BlockType.PARAGRAPH,
                    columnIndex = 0, rawText = "Inv0ice Total ₹1,450.00 billing@acme.in 12/04/2026",
                    displayText = "Inv0ice Total ₹1,450.00 billing@acme.in 12/04/2026",
                    boundingBox = NormalizedRect(0.1f, 0.1f, 0.65f, 0.24f),
                    words = words,
                    confidence = 0.90f
                )
            ),
            fullText = "Inv0ice Total ₹1,450.00 billing@acme.in 12/04/2026"
        )

        val report = engine.analyzeProcessedDocument(summary, listOf(page))
        assertEquals("Invoice & Financial Record", report.category)
        assertTrue(report.emails.contains("billing@acme.in"))
        assertTrue(report.currencyAmounts.any { it.contains("1,450.00") })
        assertTrue(report.dates.contains("12/04/2026"))
        assertTrue(report.decisionChecks.first { it.title.contains("Financial") }.passed)

        val fuzzyHits = engine.searchAndMatch("invoice", SearchMatchMode.SMART_FUZZY, listOf(summary), mapOf("inv1" to listOf(page)))
        assertEquals(1, fuzzyHits.size)
        assertEquals("w0", fuzzyHits[0].matchedWordId)
    }
}
