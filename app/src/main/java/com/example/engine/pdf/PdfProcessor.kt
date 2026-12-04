package com.example.engine.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.example.domain.model.NormalizedRect
import com.example.engine.ocr.RawOcrLine
import com.example.engine.ocr.RawOcrWord
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.StringWriter
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class PdfMetadata(
    val pageCount: Int,
    val localPdfFile: File
)

data class ExtractedPdfPage(
    val bitmap: Bitmap,
    val selectableLines: List<RawOcrLine>,
    val hasSelectableText: Boolean
)

class PdfProcessor(private val context: Context) {

    suspend fun copyPdfToStorage(uri: Uri, targetFile: File): PdfMetadata = withContext(Dispatchers.IO) {
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(targetFile).use { output ->
                input.copyTo(output)
            }
        } ?: throw IllegalStateException("Unable to open selected PDF.")

        val pfd = ParcelFileDescriptor.open(targetFile, ParcelFileDescriptor.MODE_READ_ONLY)
        val count = pfd.use { descriptor ->
            PdfRenderer(descriptor).use { renderer ->
                renderer.pageCount
            }
        }
        PdfMetadata(pageCount = count, localPdfFile = targetFile)
    }

    suspend fun extractPage(pdfFile: File, pageIndex: Int): ExtractedPdfPage = withContext(Dispatchers.IO) {
        // 1. Render page bitmap with Android PdfRenderer
        val bitmap = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
                renderer.openPage(pageIndex).use { page ->
                    val maxRenderW = 1650f
                    val scale = (maxRenderW / page.width.coerceAtLeast(1)).coerceIn(1.5f, 2.5f)
                    val w = (page.width * scale).roundToInt().coerceAtLeast(100)
                    val h = (page.height * scale).roundToInt().coerceAtLeast(100)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bmp
                }
            }
        }

        // 2. Inspect selectable text layer using PDFBox
        val selectableLines = runCatching {
            PDDocument.load(pdfFile).use { pdDoc ->
                if (pageIndex < pdDoc.numberOfPages) {
                    val pdPage = pdDoc.getPage(pageIndex)
                    val pageW = pdPage.mediaBox.width.coerceAtLeast(1f)
                    val pageH = pdPage.mediaBox.height.coerceAtLeast(1f)
                    val collector = PositionalTextStripper(pageIndex + 1, pageW, pageH)
                    collector.writeText(pdDoc, StringWriter())
                    collector.collectedLines
                } else emptyList()
            }
        }.getOrDefault(emptyList())

        val charCount = selectableLines.sumOf { it.text.count { ch -> !ch.isWhitespace() } }
        val hasSelectable = charCount >= 18

        ExtractedPdfPage(
            bitmap = bitmap,
            selectableLines = if (hasSelectable) selectableLines else emptyList(),
            hasSelectableText = hasSelectable
        )
    }

    private class PositionalTextStripper(
        pageNumberOneBased: Int,
        private val pageW: Float,
        private val pageH: Float
    ) : PDFTextStripper() {
        val collectedLines = mutableListOf<RawOcrLine>()

        init {
            startPage = pageNumberOneBased
            endPage = pageNumberOneBased
            sortByPosition = true
        }

        override fun writeString(text: String?, textPositions: MutableList<TextPosition>?) {
            val lineText = text?.trim().orEmpty()
            if (lineText.isEmpty() || textPositions.isNullOrEmpty()) return

            var minX = Float.MAX_VALUE
            var minY = Float.MAX_VALUE
            var maxX = 0f
            var maxY = 0f

            // Group contiguous non-space TextPositions into words
            val words = mutableListOf<RawOcrWord>()
            val wordBuilder = StringBuilder()
            var wMinX = Float.MAX_VALUE
            var wMinY = Float.MAX_VALUE
            var wMaxX = 0f
            var wMaxY = 0f

            fun flushWord() {
                if (wordBuilder.isNotEmpty() && wMaxX >= wMinX) {
                    val wStr = wordBuilder.toString()
                    val hasCorruptGlyph = wStr.contains('\uFFFD')
                    words.add(
                        RawOcrWord(
                            text = wStr,
                            confidence = if (hasCorruptGlyph) 0.45f else 0.99f,
                            boundingBox = NormalizedRect(
                                left = (wMinX / pageW).coerceIn(0f, 1f),
                                top = (wMinY / pageH).coerceIn(0f, 1f),
                                right = (wMaxX / pageW).coerceIn(0f, 1f),
                                bottom = (wMaxY / pageH).coerceIn(0f, 1f)
                            )
                        )
                    )
                }
                wordBuilder.clear()
                wMinX = Float.MAX_VALUE
                wMinY = Float.MAX_VALUE
                wMaxX = 0f
                wMaxY = 0f
            }

            for (pos in textPositions) {
                val unicode = pos.unicode ?: continue
                val x0 = pos.xDirAdj
                val yTop = pos.yDirAdj - pos.heightDir
                val x1 = x0 + pos.widthDirAdj
                val yBot = pos.yDirAdj + (pos.heightDir * 0.2f)

                minX = min(minX, x0)
                minY = min(minY, yTop)
                maxX = max(maxX, x1)
                maxY = max(maxY, yBot)

                if (unicode.isBlank()) {
                    flushWord()
                } else {
                    wordBuilder.append(unicode)
                    wMinX = min(wMinX, x0)
                    wMinY = min(wMinY, yTop)
                    wMaxX = max(wMaxX, x1)
                    wMaxY = max(wMaxY, yBot)
                }
            }
            flushWord()

            if (words.isNotEmpty()) {
                collectedLines.add(
                    RawOcrLine(
                        text = lineText,
                        confidence = words.map { it.confidence }.average().toFloat(),
                        boundingBox = NormalizedRect(
                            left = (minX / pageW).coerceIn(0f, 1f),
                            top = (minY / pageH).coerceIn(0f, 1f),
                            right = (maxX / pageW).coerceIn(0f, 1f),
                            bottom = (maxY / pageH).coerceIn(0f, 1f)
                        ),
                        words = words
                    )
                )
            }
        }
    }
}
