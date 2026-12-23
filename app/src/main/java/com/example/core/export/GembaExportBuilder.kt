package com.example.core.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.example.core.files.GembaAttachmentHelper
import com.example.core.time.EatDateTime
import com.example.data.local.TaskAttachmentEntity
import com.example.data.local.TaskCommentEntity
import com.example.data.local.TaskEntity
import com.example.data.local.TaskHistoryEntity
import com.example.data.local.TaskPersonEntity
import com.example.data.model.HistoryEventType
import com.example.data.model.TaskPersonRelation
import com.example.data.model.TaskStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class ExportTaskBundle(
    val task: TaskEntity,
    val people: List<TaskPersonEntity>,
    val comments: List<TaskCommentEntity>,
    val attachments: List<TaskAttachmentEntity>,
    val history: List<TaskHistoryEntity>,
)

/**
 * Generates a single ZIP export containing:
 * 1) A real spec-compliant OOXML Excel (.xlsx) workbook with 3 sheets:
 *    - Tasks
 *    - Comments
 *    - History
 * 2) A pdfs/ folder with one summary PDF per task (details, comments, history, embedded photos)
 *    plus staff-uploaded PDFs copied in unchanged.
 */
object GembaExportBuilder {
    const val MAX_EXPORT_TASKS = 500

    /**
     * Returns a private per-profile export directory inside `cacheDir/exports/`.
     * Uses a deterministic SHA-256 hash suffix so staff numbers with punctuation
     * or casing differences never collide or escape the exports root.
     */
    fun userExportDir(context: Context, staffNumber: String): File {
        val root = File(context.cacheDir, "exports").canonicalFile
        val normalized = staffNumber.trim().uppercase()
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(normalized.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(24)
        val safePrefix = normalized
            .replace(Regex("[^A-Z0-9]"), "")
            .lowercase()
            .take(12)
            .ifBlank { "user" }
        val dir = File(root, "u_${safePrefix}_$digest").canonicalFile
        require(dir.path.startsWith(root.path + File.separator)) { "Invalid export directory" }
        return dir
    }

    suspend fun buildZip(
        context: Context,
        ownerStaffNumber: String,
        bundles: List<ExportTaskBundle>,
        staffNames: Map<String, String>,
        rangeLabel: String,
        onProgress: (Float) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val exportDir = userExportDir(context, ownerStaffNumber).apply { mkdirs() }
        val fileName = "Gemba_WorkHistory_${EatDateTime.formatFileTimestamp(System.currentTimeMillis())}.zip"
        val zipFile = File(exportDir, fileName)

        fun nameOf(sn: String?): String {
            if (sn.isNullOrBlank()) return ""
            val n = staffNames[sn]
            return if (n.isNullOrBlank()) sn else "$n ($sn)"
        }

        val totalSteps = (bundles.size + 2).coerceAtLeast(1)
        var step = 0
        onProgress(0.05f)

        // 1. Generate Excel .xlsx workbook bytes
        val xlsxBytes = buildXlsxWorkbook(bundles, ::nameOf)
        step++
        onProgress(step.toFloat() / totalSteps)

        // 2. Write outer ZIP archive
        ZipOutputStream(FileOutputStream(zipFile).buffered()).use { zip ->
            zip.putNextEntry(ZipEntry("Gemba_Work_History.xlsx"))
            zip.write(xlsxBytes)
            zip.closeEntry()

            val usedPdfNames = mutableSetOf<String>()
            fun uniqueName(base: String, ext: String): String {
                var candidate = "$base.$ext"
                var i = 2
                while (!usedPdfNames.add(candidate.lowercase())) {
                    candidate = "${base}_$i.$ext"
                    i++
                }
                return candidate
            }

            bundles.forEach { bundle ->
                val titleSlug = GembaAttachmentHelper.sanitizeFileName(bundle.task.title)
                val woSlug = bundle.task.latestWorkOrderNumber
                    ?.takeIf { it.isNotBlank() }
                    ?.let { "_${GembaAttachmentHelper.sanitizeFileName(it)}" }
                    ?: ""
                val summaryPdfName = uniqueName("${titleSlug}${woSlug}_Summary", "pdf")

                val summaryPdfBytes = renderTaskSummaryPdf(bundle, ::nameOf, rangeLabel)
                zip.putNextEntry(ZipEntry("pdfs/$summaryPdfName"))
                zip.write(summaryPdfBytes)
                zip.closeEntry()

                // Copy staff-uploaded PDFs unchanged
                bundle.attachments
                    .filter { it.mimeType == "application/pdf" }
                    .forEach { att ->
                        val src = File(att.localPath)
                        if (src.exists()) {
                            val attBase = GembaAttachmentHelper.sanitizeFileName(
                                "${titleSlug}${woSlug}_${att.fileName.substringBeforeLast('.')}"
                            )
                            val entryName = uniqueName(attBase, "pdf")
                            zip.putNextEntry(ZipEntry("pdfs/$entryName"))
                            src.inputStream().use { input -> input.copyTo(zip) }
                            zip.closeEntry()
                        }
                    }

                step++
                onProgress((step.toFloat() / totalSteps).coerceIn(0.1f, 0.98f))
            }
        }
        onProgress(1f)
        zipFile
    }

    private fun buildXlsxWorkbook(
        bundles: List<ExportTaskBundle>,
        nameOf: (String?) -> String,
    ): ByteArray {
        val taskHeaders = listOf(
            "Title", "Status", "Created By", "Created Date (EAT)", "Due Date (EAT)",
            "Assigned", "Workers", "Contributors", "Completed By", "Completed Date (EAT)",
            "All Work Order Numbers & Dates", "Accepted By", "Accepted Date (EAT)",
            "Resolved By", "Resolved Date (EAT)",
        )
        val taskRows = bundles.map { b ->
            val t = b.task
            val assigned = b.people.filter { it.relation == TaskPersonRelation.ASSIGNED.name }
                .joinToString("; ") { nameOf(it.staffNumber) }
            val workers = b.people.filter { it.relation == TaskPersonRelation.WORKING.name }
                .joinToString("; ") { nameOf(it.staffNumber) }
            val contributors = b.people.filter { it.relation == TaskPersonRelation.CONTRIBUTOR.name }
                .joinToString("; ") { nameOf(it.staffNumber) }
            val allWos = b.history
                .filter { !it.workOrderNumber.isNullOrBlank() }
                .joinToString("; ") {
                    "${it.workOrderNumber} (${EatDateTime.formatDateTimeShort(it.createdAtMillis)})"
                }
                .ifBlank { t.latestWorkOrderNumber.orEmpty() }

            listOf(
                t.title,
                TaskStatus.fromRaw(t.status).label,
                nameOf(t.createdBy),
                EatDateTime.formatDateTime(t.createdAtMillis),
                EatDateTime.formatDate(t.dueDateMillis),
                assigned,
                workers,
                contributors,
                nameOf(t.completedBy),
                t.completedAtMillis?.let { EatDateTime.formatDateTime(it) }.orEmpty(),
                allWos,
                nameOf(t.acceptedBy),
                t.acceptedAtMillis?.let { EatDateTime.formatDateTime(it) }.orEmpty(),
                nameOf(t.resolvedBy),
                t.resolvedAtMillis?.let { EatDateTime.formatDateTime(it) }.orEmpty(),
            )
        }

        val commentHeaders = listOf("Task", "Author", "Date/Time (EAT)", "Text", "Attachment Names")
        val commentRows = bundles.flatMap { b ->
            val unlinkedAtts = b.attachments.filter { it.commentId == null }
            val rows = b.comments.map { c ->
                val linkedNames = b.attachments.filter { it.commentId == c.id }
                    .joinToString("; ") { it.fileName }
                listOf(
                    b.task.title,
                    nameOf(c.authorStaffNumber),
                    EatDateTime.formatDateTime(c.createdAtMillis),
                    c.text,
                    linkedNames,
                )
            }
            if (unlinkedAtts.isNotEmpty()) {
                rows + listOf(
                    listOf(
                        b.task.title,
                        "Task attachments",
                        EatDateTime.formatDateTime(unlinkedAtts.first().uploadedAtMillis),
                        "${unlinkedAtts.size} file(s) attached to task",
                        unlinkedAtts.joinToString("; ") { it.fileName },
                    )
                )
            } else {
                rows
            }
        }

        val historyHeaders = listOf("Task", "Event", "Person", "Date/Time (EAT)", "Details / Work Order")
        val historyRows = bundles.flatMap { b ->
            b.history.map { h ->
                listOf(
                    b.task.title,
                    HistoryEventType.fromRaw(h.eventType).label,
                    nameOf(h.actorStaffNumber),
                    EatDateTime.formatDateTime(h.createdAtMillis),
                    buildString {
                        append(h.summary)
                        if (!h.workOrderNumber.isNullOrBlank()) {
                            append(" [WO: ${h.workOrderNumber}]")
                        }
                    },
                )
            }
        }

        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z ->
            fun put(path: String, xml: String) {
                z.putNextEntry(ZipEntry(path))
                z.write(xml.toByteArray(Charsets.UTF_8))
                z.closeEntry()
            }

            put(
                "[Content_Types].xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
  <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
  <Override PartName="/xl/worksheets/sheet2.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
  <Override PartName="/xl/worksheets/sheet3.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
  <Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
</Types>""",
            )
            put(
                "_rels/.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>""",
            )
            put(
                "xl/workbook.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets>
    <sheet name="Tasks" sheetId="1" r:id="rId1"/>
    <sheet name="Comments" sheetId="2" r:id="rId2"/>
    <sheet name="History" sheetId="3" r:id="rId3"/>
  </sheets>
</workbook>""",
            )
            put(
                "xl/_rels/workbook.xml.rels",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
  <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet2.xml"/>
  <Relationship Id="rId3" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet3.xml"/>
  <Relationship Id="rId4" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
</Relationships>""",
            )
            put(
                "xl/styles.xml",
                """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <fonts count="2">
    <font><sz val="10"/><name val="Calibri"/><color rgb="FF0F1B24"/></font>
    <font><b/><sz val="10"/><name val="Calibri"/><color rgb="FFFFFFFF"/></font>
  </fonts>
  <fills count="3">
    <fill><patternFill patternType="none"/></fill>
    <fill><patternFill patternType="gray125"/></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FF0D3B4F"/><bgColor indexed="64"/></patternFill></fill>
  </fills>
  <borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders>
  <cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
  <cellXfs count="2">
    <xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0" applyAlignment="1"><alignment wrapText="1" vertical="top"/></xf>
    <xf numFmtId="0" fontId="1" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1" applyAlignment="1"><alignment vertical="center"/></xf>
  </cellXfs>
</styleSheet>""",
            )
            put("xl/worksheets/sheet1.xml", buildSheetXml(taskHeaders, taskRows))
            put("xl/worksheets/sheet2.xml", buildSheetXml(commentHeaders, commentRows))
            put("xl/worksheets/sheet3.xml", buildSheetXml(historyHeaders, historyRows))
        }
        return out.toByteArray()
    }

    private fun buildSheetXml(headers: List<String>, rows: List<List<String>>): String {
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">""")
        sb.append("""<sheetViews><sheetView workbookViewId="0"><pane ySplit="1" topLeftCell="A2" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews>""")
        sb.append("<cols>")
        headers.forEachIndexed { idx, h ->
            val width = (h.length + 10).coerceIn(16, 40)
            sb.append("""<col min="${idx + 1}" max="${idx + 1}" width="$width" customWidth="1"/>""")
        }
        sb.append("</cols><sheetData>")
        // Header row
        sb.append("""<row r="1" ht="24" customHeight="1">""")
        headers.forEachIndexed { col, text ->
            val ref = "${colLetter(col)}1"
            sb.append("""<c r="$ref" t="inlineStr" s="1"><is><t xml:space="preserve">${xmlEscape(text)}</t></is></c>""")
        }
        sb.append("</row>")
        // Data rows
        rows.forEachIndexed { rIdx, row ->
            val excelRow = rIdx + 2
            sb.append("""<row r="$excelRow">""")
            row.forEachIndexed { col, value ->
                val ref = "${colLetter(col)}$excelRow"
                sb.append("""<c r="$ref" t="inlineStr" s="0"><is><t xml:space="preserve">${xmlEscape(value)}</t></is></c>""")
            }
            sb.append("</row>")
        }
        sb.append("</sheetData></worksheet>")
        return sb.toString()
    }

    private fun colLetter(index: Int): String {
        var i = index
        val sb = StringBuilder()
        while (i >= 0) {
            sb.insert(0, ('A' + (i % 26)))
            i = i / 26 - 1
        }
        return sb.toString()
    }

    private fun xmlEscape(s: String): String {
        return buildString(s.length) {
            s.forEach { ch ->
                when (ch) {
                    '&' -> append("&amp;")
                    '<' -> append("&lt;")
                    '>' -> append("&gt;")
                    '"' -> append("&quot;")
                    '\'' -> append("&apos;")
                    else -> if (ch.code >= 0x20 || ch == '\n' || ch == '\r' || ch == '\t') append(ch)
                }
            }
        }
    }

    private fun renderTaskSummaryPdf(
        bundle: ExportTaskBundle,
        nameOf: (String?) -> String,
        rangeLabel: String,
    ): ByteArray {
        val pageWidth = 595 // A4 pt
        val pageHeight = 842
        val margin = 40f
        val contentWidth = pageWidth - margin * 2

        val pdf = PdfDocument()
        var pageNum = 1
        var page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
        var canvas = page.canvas
        var y = margin

        val headerBg = Paint().apply { color = Color.parseColor("#0D3B4F") }
        val accentPaint = Paint().apply { color = Color.parseColor("#D97706") }
        val titlePaint = Paint().apply {
            color = Color.WHITE
            textSize = 18f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isAntiAlias = true
        }
        val subtitlePaint = Paint().apply {
            color = Color.parseColor("#D5E6EE")
            textSize = 9.5f
            isAntiAlias = true
        }
        val sectionPaint = Paint().apply {
            color = Color.parseColor("#0D3B4F")
            textSize = 12f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isAntiAlias = true
        }
        val bodyPaint = Paint().apply {
            color = Color.parseColor("#0F1B24")
            textSize = 10f
            isAntiAlias = true
        }
        val mutedPaint = Paint().apply {
            color = Color.parseColor("#475866")
            textSize = 9f
            isAntiAlias = true
        }
        val linePaint = Paint().apply {
            color = Color.parseColor("#CBD5E1")
            strokeWidth = 1f
        }

        fun ensureSpace(needed: Float) {
            if (y + needed > pageHeight - margin) {
                pdf.finishPage(page)
                pageNum++
                page = pdf.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNum).create())
                canvas = page.canvas
                y = margin
            }
        }

        fun drawWrapped(text: String, paint: Paint, lineHeight: Float = 14f) {
            val words = text.split(Regex("\\s+"))
            var line = ""
            words.forEach { w ->
                val candidate = if (line.isEmpty()) w else "$line $w"
                if (paint.measureText(candidate) > contentWidth && line.isNotEmpty()) {
                    ensureSpace(lineHeight + 2f)
                    canvas.drawText(line, margin, y, paint)
                    y += lineHeight
                    line = w
                } else {
                    line = candidate
                }
            }
            if (line.isNotEmpty()) {
                ensureSpace(lineHeight + 2f)
                canvas.drawText(line, margin, y, paint)
                y += lineHeight
            }
        }

        // Top KenGen / Gemba banner
        canvas.drawRect(0f, 0f, pageWidth.toFloat(), 74f, headerBg)
        canvas.drawRect(0f, 74f, pageWidth.toFloat(), 78f, accentPaint)
        canvas.drawText("GEMBA — KENGEN TASK SUMMARY", margin, 32f, titlePaint)
        canvas.drawText("Export range: $rangeLabel  •  Generated ${EatDateTime.formatDateTime(System.currentTimeMillis())}", margin, 52f, subtitlePaint)
        y = 104f

        val t = bundle.task
        drawWrapped(t.title, sectionPaint.apply { textSize = 16f }, 20f)
        sectionPaint.textSize = 12f
        y += 6f

        val assigned = bundle.people.filter { it.relation == TaskPersonRelation.ASSIGNED.name }
            .joinToString(", ") { nameOf(it.staffNumber) }.ifBlank { "None" }
        val workers = bundle.people.filter { it.relation == TaskPersonRelation.WORKING.name }
            .joinToString(", ") { nameOf(it.staffNumber) }.ifBlank { "None" }
        val contributors = bundle.people.filter { it.relation == TaskPersonRelation.CONTRIBUTOR.name }
            .joinToString(", ") { nameOf(it.staffNumber) }.ifBlank { "None" }

        val metaRows = listOf(
            "Status" to TaskStatus.fromRaw(t.status).label,
            "Due Date" to EatDateTime.formatDate(t.dueDateMillis),
            "Latest Work Order" to (t.latestWorkOrderNumber ?: "—"),
            "Created" to "${nameOf(t.createdBy)} on ${EatDateTime.formatDateTime(t.createdAtMillis)}",
            "Assigned" to assigned,
            "Working" to workers,
            "Contributors" to contributors,
            "Completed By" to if (t.completedBy != null) "${nameOf(t.completedBy)} (${t.completedAtMillis?.let(EatDateTime::formatDateTime) ?: ""})" else "—",
            "Accepted By" to if (t.acceptedBy != null) "${nameOf(t.acceptedBy)} (${t.acceptedAtMillis?.let(EatDateTime::formatDateTime) ?: ""})" else "—",
            "Resolved By" to if (t.resolvedBy != null) "${nameOf(t.resolvedBy)} (${t.resolvedAtMillis?.let(EatDateTime::formatDateTime) ?: ""})" else "—",
        )
        metaRows.forEach { (k, v) ->
            drawWrapped("$k: $v", bodyPaint)
        }
        y += 8f
        canvas.drawLine(margin, y, pageWidth - margin, y, linePaint)
        y += 18f

        // Comments section
        ensureSpace(24f)
        canvas.drawText("COMMENTS (${bundle.comments.size})", margin, y, sectionPaint)
        y += 16f
        if (bundle.comments.isEmpty()) {
            drawWrapped("No comments recorded.", mutedPaint)
        } else {
            bundle.comments.forEach { c ->
                drawWrapped("${nameOf(c.authorStaffNumber)} • ${EatDateTime.formatDateTime(c.createdAtMillis)}", mutedPaint, 12f)
                drawWrapped(c.text, bodyPaint, 14f)
                y += 6f
            }
        }
        y += 8f
        canvas.drawLine(margin, y, pageWidth - margin, y, linePaint)
        y += 18f

        // History section
        ensureSpace(24f)
        canvas.drawText("HISTORY LOG (${bundle.history.size})", margin, y, sectionPaint)
        y += 16f
        bundle.history.forEach { h ->
            val woPart = h.workOrderNumber?.takeIf { it.isNotBlank() }?.let { " [WO: $it]" }.orEmpty()
            drawWrapped("${EatDateTime.formatDateTimeShort(h.createdAtMillis)} — ${HistoryEventType.fromRaw(h.eventType).label} by ${nameOf(h.actorStaffNumber)}: ${h.summary}$woPart", bodyPaint, 13f)
        }

        // Embedded photos
        val photoAttachments = bundle.attachments.filter { it.mimeType.startsWith("image/") }
        if (photoAttachments.isNotEmpty()) {
            y += 12f
            canvas.drawLine(margin, y, pageWidth - margin, y, linePaint)
            y += 18f
            ensureSpace(24f)
            canvas.drawText("ATTACHED PHOTOS (${photoAttachments.size})", margin, y, sectionPaint)
            y += 14f
            photoAttachments.forEach { att ->
                val bmp = decodeScaledBitmap(att.localPath, maxDim = 900) ?: return@forEach
                val targetW = contentWidth.coerceAtMost(420f)
                val ratio = bmp.height.toFloat() / bmp.width.coerceAtLeast(1)
                val targetH = (targetW * ratio).coerceAtMost(300f)
                ensureSpace(targetH + 28f)
                canvas.drawText("${att.fileName} — ${nameOf(att.uploadedBy)}", margin, y + 10f, mutedPaint)
                y += 16f
                val dst = Rect(margin.toInt(), y.toInt(), (margin + targetW).toInt(), (y + targetH).toInt())
                canvas.drawBitmap(bmp, null, dst, null)
                bmp.recycle()
                y += targetH + 14f
            }
        }

        pdf.finishPage(page)
        return ByteArrayOutputStream().use { bos ->
            pdf.writeTo(bos)
            pdf.close()
            bos.toByteArray()
        }
    }

    private fun decodeScaledBitmap(path: String, maxDim: Int): Bitmap? {
        val file = File(path)
        if (!file.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        var sample = 1
        while (bounds.outWidth / sample > maxDim || bounds.outHeight / sample > maxDim) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeFile(path, opts)
    }
}
