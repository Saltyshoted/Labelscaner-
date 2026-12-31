package com.labelscanner.app

import android.content.ContentValues
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object PdfExporter {

    fun exportAllTabsToPdf(
        context: Context,
        tabs: List<LabelTab>,
        dateFilterKey: String? = null
    ): String? {
        val filteredTabs = tabs.map { tab ->
            val rows = if (dateFilterKey.isNullOrBlank()) tab.rows else tab.rows.filter { it.dateKey == dateFilterKey }
            tab.copy(rows = rows)
        }.filter { it.rows.isNotEmpty() }

        if (filteredTabs.isEmpty()) return null

        val doc = PdfDocument()
        val pageWidth = 595 // A4
        val pageHeight = 842
        val margin = 32f
        val endX = pageWidth - margin
        val rowHeight = 26f
        val defectLineHeight = 16f

        var pageNumber = 1
        var pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create()
        var page = doc.startPage(pageInfo)
        var canvas = page.canvas

        val docTitlePaint = Paint().apply {
            color = Color.BLACK
            textSize = 18f
            isFakeBoldText = true
            isAntiAlias = true
        }
        val sectionTitlePaint = Paint().apply {
            color = Color.BLACK
            textSize = 14f
            isFakeBoldText = true
            isAntiAlias = true
        }
        val headerPaint = Paint().apply {
            color = Color.BLACK
            textSize = 10.5f
            isFakeBoldText = true
            isAntiAlias = true
        }
        val textPaint = Paint().apply {
            color = Color.BLACK
            textSize = 10f
            isAntiAlias = true
        }
        val defectPaint = Paint().apply {
            color = Color.rgb(180, 30, 30)
            textSize = 9f
            isAntiAlias = true
        }
        val statusPaint = Paint().apply {
            textSize = 9.5f
            isFakeBoldText = true
            isAntiAlias = true
        }
        val linePaint = Paint().apply {
            color = Color.GRAY
            strokeWidth = 0.8f
        }
        val headerBgPaint = Paint().apply {
            color = Color.rgb(235, 238, 243)
        }

        val dateStr = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.getDefault()).format(Date())
        var y = margin + 18f

        fun newPage() {
            doc.finishPage(page)
            pageNumber++
            pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber).create()
            page = doc.startPage(pageInfo)
            canvas = page.canvas
            y = margin + 16f
        }

        fun ensureSpace(needed: Float) {
            if (y + needed > pageHeight - margin) {
                newPage()
            }
        }

        // Загальна шапка документа (без часу виявлення браку і без фото браку)
        val titleText = if (dateFilterKey.isNullOrBlank()) {
            "Зведений звіт (усі вкладки)"
        } else {
            "Зведений звіт за $dateFilterKey"
        }
        canvas.drawText(titleText, margin, y, docTitlePaint)
        y += 16f
        canvas.drawText("Дата експорту: $dateStr", margin, y, textPaint)
        y += 14f

        val allRows = filteredTabs.flatMap { it.rows }
        val normalCount = allRows.count { it.status == OrderStatus.NORMAL }
        val defectCount = allRows.count { it.status == OrderStatus.DEFECT }
        val readyCount = allRows.count { it.status == OrderStatus.READY }
        canvas.drawText(
            "Всього записів: ${allRows.size}  |  Нормальний: $normalCount  |  Брак: $defectCount  |  Готовий: $readyCount",
            margin,
            y,
            textPaint
        )
        y += 22f

        fun drawTableHeader(c: Canvas, isCutting: Boolean) {
            val x1 = margin
            val x2 = x1 + 28f
            val x3 = if (isCutting) x2 + 125f else x2 + 215f
            val x4 = if (isCutting) x3 + 120f else x3
            val x5 = if (isCutting) x4 + 100f else x4 + 120f

            c.drawRect(x1, y, endX, y + rowHeight, headerBgPaint)
            c.drawLine(x1, y, endX, y, linePaint)
            c.drawText("№", x1 + 6f, y + 17f, headerPaint)
            c.drawText("Основний код", x2 + 6f, y + 17f, headerPaint)
            if (isCutting) {
                c.drawText("Код порізки", x3 + 6f, y + 17f, headerPaint)
                c.drawText("№ деталі", x4 + 6f, y + 17f, headerPaint)
            } else {
                c.drawText("№ деталі", x3 + 6f, y + 17f, headerPaint)
            }
            c.drawText("Статус", x5 + 6f, y + 17f, headerPaint)
            y += rowHeight
            c.drawLine(x1, y, endX, y, linePaint)
        }

        filteredTabs.forEach { tab ->
            val isCutting = tab.mode == ScanMode.CUTTING
            ensureSpace(70f)

            canvas.drawText("${tab.title} (${tab.mode.label}) — ${tab.rows.size} шт.", margin, y + 12f, sectionTitlePaint)
            y += 20f
            drawTableHeader(canvas, isCutting)

            tab.rows.forEachIndexed { index, row ->
                val hasDefectNote = row.status == OrderStatus.DEFECT && row.defectNote.isNotBlank()
                val neededHeight = if (hasDefectNote) rowHeight + defectLineHeight else rowHeight

                if (y + neededHeight > pageHeight - margin) {
                    newPage()
                    canvas.drawText("${tab.title} (продовження)", margin, y + 12f, sectionTitlePaint)
                    y += 20f
                    drawTableHeader(canvas, isCutting)
                }

                val x1 = margin
                val x2 = x1 + 28f
                val x3 = if (isCutting) x2 + 125f else x2 + 215f
                val x4 = if (isCutting) x3 + 120f else x3
                val x5 = if (isCutting) x4 + 100f else x4 + 120f

                canvas.drawText("${index + 1}", x1 + 6f, y + 17f, textPaint)
                canvas.drawText(row.mainCode, x2 + 6f, y + 17f, textPaint)
                if (isCutting) {
                    canvas.drawText(row.secondCode, x3 + 6f, y + 17f, textPaint)
                    canvas.drawText(row.partNumber, x4 + 6f, y + 17f, textPaint)
                } else {
                    canvas.drawText(row.partNumber, x3 + 6f, y + 17f, textPaint)
                }

                statusPaint.color = row.status.colorHex.toInt()
                val statusLabel = if (row.status == OrderStatus.READY) "Готовий до відпр." else row.status.title
                canvas.drawText(statusLabel, x5 + 6f, y + 17f, statusPaint)

                y += rowHeight

                if (hasDefectNote) {
                    val noteText = "Дефект: ${row.defectNote.trim()}"
                    canvas.drawText(noteText.take(90), x2 + 6f, y + 10f, defectPaint)
                    y += defectLineHeight
                }

                canvas.drawLine(x1, y, endX, y, linePaint)
            }

            y += 22f
        }

        doc.finishPage(page)

        val fileName = "Zvit_Zamovlen_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())}.pdf"

        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/pdf")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                uri?.let {
                    context.contentResolver.openOutputStream(it)?.use { os -> doc.writeTo(os) }
                }
                "Downloads/$fileName"
            } else {
                val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                if (!dir.exists()) dir.mkdirs()
                val file = File(dir, fileName)
                FileOutputStream(file).use { doc.writeTo(it) }
                file.absolutePath
            }
        } catch (_: Exception) {
            null
        } finally {
            doc.close()
        }
    }
}
