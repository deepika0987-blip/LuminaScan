package com.example.engine.pdf

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import com.example.domain.model.BlockType
import com.example.domain.model.DocumentPageData
import com.example.domain.model.DocumentSummary
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

enum class ExportFormat(val extension: String, val mimeType: String, val label: String) {
    TXT("txt", "text/plain", "Plain Text (.txt)"),
    DOCX("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "Word Document (.docx)"),
    PDF("pdf", "application/pdf", "Searchable PDF (.pdf)")
}

class DocumentExporter(private val context: Context) {

    private val exportsDir: File
        get() = File(context.filesDir, "exports").apply { if (!exists()) mkdirs() }

    suspend fun exportToCacheFile(
        summary: DocumentSummary,
        pages: List<DocumentPageData>,
        format: ExportFormat
    ): File = withContext(Dispatchers.IO) {
        val safeTitle = summary.title.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(40).ifBlank { "document" }
        val outFile = File(exportsDir, "${safeTitle}_${summary.id.take(6)}.${format.extension}")
        FileOutputStream(outFile).use { stream ->
            writeDocument(summary, pages, format, stream)
        }
        outFile
    }

    suspend fun exportToUri(
        uri: Uri,
        summary: DocumentSummary,
        pages: List<DocumentPageData>,
        format: ExportFormat
    ) = withContext(Dispatchers.IO) {
        context.contentResolver.openOutputStream(uri)?.use { stream ->
            writeDocument(summary, pages, format, stream)
        } ?: throw IllegalStateException("Cannot open destination for export.")
    }

    private fun writeDocument(
        summary: DocumentSummary,
        pages: List<DocumentPageData>,
        format: ExportFormat,
        output: OutputStream
    ) {
        when (format) {
            ExportFormat.TXT -> writeTxt(summary, pages, output)
            ExportFormat.DOCX -> writeDocx(summary, pages, output)
            ExportFormat.PDF -> writeSearchablePdf(summary, pages, output)
        }
    }

    private fun writeTxt(summary: DocumentSummary, pages: List<DocumentPageData>, output: OutputStream) {
        val sb = StringBuilder()
        sb.appendLine(summary.title)
        sb.appendLine("Language: ${summary.detectedLanguage} | Pages: ${pages.size} | Confidence: ${(summary.averageConfidence * 100).toInt()}%")
        sb.appendLine("============================================================")
        pages.forEach { page ->
            sb.appendLine()
            sb.appendLine("--- Page ${page.pageIndex + 1} ---")
            page.lines.forEach { line ->
                when (line.blockType) {
                    BlockType.HEADING -> {
                        sb.appendLine()
                        sb.appendLine("## ${line.displayText}")
                    }
                    BlockType.TABLE_ROW -> {
                        sb.appendLine(line.words.joinToString(" | ") { it.text })
                    }
                    else -> sb.appendLine(line.displayText)
                }
            }
        }
        output.write(sb.toString().toByteArray(Charsets.UTF_8))
    }

    private fun writeDocx(summary: DocumentSummary, pages: List<DocumentPageData>, output: OutputStream) {
        val contentTypes = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
              <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
              <Default Extension="xml" ContentType="application/xml"/>
              <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
            </Types>
        """.trimIndent()

        val rootRels = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
              <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
            </Relationships>
        """.trimIndent()

        val bodyXml = buildString {
            append("""<w:p><w:r><w:rPr><w:b/><w:sz w:val="36"/></w:rPr><w:t>${xmlEscape(summary.title)}</w:t></w:r></w:p>""")
            pages.forEachIndexed { idx, page ->
                if (idx > 0) {
                    append("""<w:p><w:r><w:br w:type="page"/></w:r></w:p>""")
                }
                page.lines.forEach { line ->
                    val text = if (line.blockType == BlockType.TABLE_ROW) {
                        line.words.joinToString("   |   ") { it.text }
                    } else {
                        line.displayText
                    }
                    val escaped = xmlEscape(text)
                    if (line.blockType == BlockType.HEADING) {
                        append("""<w:p><w:r><w:rPr><w:b/><w:sz w:val="28"/></w:rPr><w:t xml:space="preserve">$escaped</w:t></w:r></w:p>""")
                    } else {
                        append("""<w:p><w:r><w:rPr><w:sz w:val="22"/></w:rPr><w:t xml:space="preserve">$escaped</w:t></w:r></w:p>""")
                    }
                }
            }
        }

        val docXml = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
              <w:body>
                $bodyXml
                <w:sectPr/>
              </w:body>
            </w:document>
        """.trimIndent()

        ZipOutputStream(output).use { zip ->
            zip.putNextEntry(ZipEntry("[Content_Types].xml"))
            zip.write(contentTypes.toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            zip.putNextEntry(ZipEntry("_rels/.rels"))
            zip.write(rootRels.toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            zip.putNextEntry(ZipEntry("word/document.xml"))
            zip.write(docXml.toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
    }

    private fun writeSearchablePdf(summary: DocumentSummary, pages: List<DocumentPageData>, output: OutputStream) {
        PDDocument().use { pdDoc ->
            pdDoc.documentInformation.title = summary.title
            pages.forEach { page ->
                val bmp = BitmapFactory.decodeFile(page.enhancedImagePath)
                    ?: BitmapFactory.decodeFile(page.originalImagePath)
                val pageRect = if (bmp != null) {
                    val aspect = bmp.height.toFloat() / bmp.width.coerceAtLeast(1)
                    PDRectangle(595f, 595f * aspect)
                } else {
                    PDRectangle.A4
                }
                val pdPage = PDPage(pageRect)
                pdDoc.addPage(pdPage)

                PDPageContentStream(pdDoc, pdPage).use { cs ->
                    if (bmp != null) {
                        val pdImage = JPEGFactory.createFromImage(pdDoc, bmp, 0.88f)
                        cs.drawImage(pdImage, 0f, 0f, pageRect.width, pageRect.height)
                        bmp.recycle()
                    }
                    // Invisible searchable text overlay aligned to normalized bounding boxes
                    cs.setRenderingMode(RenderingMode.NEITHER)
                    page.lines.forEach { line ->
                        line.words.forEach { word ->
                            val safeWinAnsi = toWinAnsiSafe(word.text)
                            if (safeWinAnsi.isNotBlank()) {
                                val x = (word.boundingBox.left * pageRect.width).coerceIn(4f, pageRect.width - 10f)
                                val y = ((1f - word.boundingBox.bottom) * pageRect.height).coerceIn(4f, pageRect.height - 10f)
                                val fontSize = (word.boundingBox.height * pageRect.height * 0.85f).coerceIn(6f, 28f)
                                cs.beginText()
                                cs.setFont(PDType1Font.HELVETICA, fontSize)
                                cs.newLineAtOffset(x, y)
                                runCatching { cs.showText(safeWinAnsi) }
                                cs.endText()
                            }
                        }
                    }
                }
            }
            pdDoc.save(output)
        }
    }

    private fun toWinAnsiSafe(input: String): String =
        input.map { ch -> if (ch.code in 32..126) ch else ' ' }.joinToString("").trim()

    private fun xmlEscape(text: String): String = text
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")
}
