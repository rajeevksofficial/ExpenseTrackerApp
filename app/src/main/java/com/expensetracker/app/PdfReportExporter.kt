package com.expensetracker.app

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object PdfReportExporter {

    private const val PAGE_WIDTH = 595
    private const val PAGE_HEIGHT = 842
    private const val MARGIN_LEFT = 36f
    private const val MARGIN_RIGHT = 559f
    private const val MAX_CONTENT_Y = 786f
    private const val FOOTER_LINE_Y = 808f
    private const val FOOTER_TEXT_Y = 824f
    private const val CONTINUATION_TOP_Y = 66f
    private const val ROW_HEIGHT = 18f

    private const val PRIMARY_COLOR = 0xFF10B981.toInt()
    private const val DARK_COLOR = 0xFF0F172A.toInt()
    private const val GRAY_COLOR = 0xFF64748B.toInt()
    private const val LIGHT_BG = 0xFFF1F5F9.toInt()
    private const val ALT_ROW_BG = 0xFFF8FAFC.toInt()
    private const val HEADER_BG = 0xFFE2E8F0.toInt()
    private const val DIVIDER_COLOR = 0xFFCBD5E1.toInt()

    fun exportToPdf(
        context: Context,
        periodTitle: String,
        expenses: List<Expense>,
        categorySummaries: List<CategorySummary>
    ): File {
        val pdfDoc = PdfDocument()
        val paint = Paint().apply { isAntiAlias = true }
        val currencySymbol = CurrencyManager.getCurrencySymbol(context)
        val totalSpent = expenses.sumOf { it.amount }
        val generatedDate = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault()).format(Date())

        var pageNumber = 1
        var page = startPage(pdfDoc, pageNumber)
        var canvas = page.canvas

        // 1. Top Header Banner (Page 1)
        paint.color = PRIMARY_COLOR
        canvas.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), 90f, paint)

        paint.color = Color.WHITE
        paint.textSize = 24f
        paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        canvas.drawText("Expense Tracker Report", MARGIN_LEFT, 45f, paint)

        paint.textSize = 13f
        paint.typeface = Typeface.DEFAULT
        canvas.drawText("Period: $periodTitle", MARGIN_LEFT, 68f, paint)

        paint.textAlign = Paint.Align.RIGHT
        canvas.drawText("Generated: $generatedDate", MARGIN_RIGHT, 68f, paint)
        paint.textAlign = Paint.Align.LEFT

        var y = 112f

        // 2. Summary Box
        paint.color = LIGHT_BG
        canvas.drawRoundRect(MARGIN_LEFT, y, MARGIN_RIGHT, y + 65f, 12f, 12f, paint)

        paint.color = DARK_COLOR
        paint.textSize = 11f
        paint.typeface = Typeface.DEFAULT
        canvas.drawText("TOTAL EXPENDITURE", 54f, y + 25f, paint)
        canvas.drawText("TRANSACTIONS", 240f, y + 25f, paint)
        canvas.drawText("TOP CATEGORY", 390f, y + 25f, paint)

        paint.textSize = 18f
        paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        paint.color = PRIMARY_COLOR
        canvas.drawText(String.format(Locale.US, "%s%.2f", currencySymbol, totalSpent), 54f, y + 50f, paint)

        paint.color = DARK_COLOR
        canvas.drawText("${expenses.size}", 240f, y + 50f, paint)
        val topCat = ellipsizeText(categorySummaries.firstOrNull()?.category ?: "N/A", paint, 155f)
        canvas.drawText(topCat, 390f, y + 50f, paint)

        y += 92f

        // 3. Category Breakdown (All categories, paginated if needed)
        if (categorySummaries.isNotEmpty()) {
            paint.color = DARK_COLOR
            paint.textSize = 14f
            paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            canvas.drawText("Category Breakdown", MARGIN_LEFT, y, paint)
            y += 16f

            drawCategoryTableHeader(canvas, paint, y)
            y += 20f

            for (cat in categorySummaries) {
                if (y + 16f > MAX_CONTENT_Y) {
                    drawFooter(canvas, paint, periodTitle, pageNumber)
                    pdfDoc.finishPage(page)
                    pageNumber++
                    page = startPage(pdfDoc, pageNumber)
                    canvas = page.canvas
                    y = drawContinuationHeader(canvas, paint, periodTitle, generatedDate)
                    drawCategoryTableHeader(canvas, paint, y)
                    y += 20f
                }

                paint.textSize = 10f
                paint.typeface = Typeface.DEFAULT
                paint.color = DARK_COLOR
                canvas.drawText(ellipsizeText(cat.category, paint, 190f), 40f, y, paint)
                canvas.drawText(String.format(Locale.US, "%s%.2f", currencySymbol, cat.totalAmount), 240f, y, paint)
                canvas.drawText(String.format(Locale.US, "%.1f%%", cat.percentage), 360f, y, paint)
                y += 16f
            }

            y += 16f
        }

        // 4. Itemized Transaction Table (All transactions across multiple pages)
        if (y + 58f > MAX_CONTENT_Y) {
            drawFooter(canvas, paint, periodTitle, pageNumber)
            pdfDoc.finishPage(page)
            pageNumber++
            page = startPage(pdfDoc, pageNumber)
            canvas = page.canvas
            y = drawContinuationHeader(canvas, paint, periodTitle, generatedDate)
        }

        paint.color = DARK_COLOR
        paint.textSize = 14f
        paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        canvas.drawText("Itemized Expenses (${expenses.size})", MARGIN_LEFT, y, paint)
        y += 18f

        drawTransactionsTableHeader(canvas, paint, y)
        y += 16f

        val itemDateFormat = SimpleDateFormat("dd/MM/yyyy", Locale.getDefault())
        var isAlt = false

        for (exp in expenses) {
            if (y + ROW_HEIGHT > MAX_CONTENT_Y) {
                drawFooter(canvas, paint, periodTitle, pageNumber)
                pdfDoc.finishPage(page)
                pageNumber++
                page = startPage(pdfDoc, pageNumber)
                canvas = page.canvas
                y = drawContinuationHeader(canvas, paint, periodTitle, generatedDate)
                drawTransactionsTableHeader(canvas, paint, y)
                y += 16f
                isAlt = false
            }

            if (isAlt) {
                paint.color = ALT_ROW_BG
                canvas.drawRect(MARGIN_LEFT, y - 11f, MARGIN_RIGHT, y + 5f, paint)
            }
            isAlt = !isAlt

            paint.textSize = 9.5f
            paint.typeface = Typeface.DEFAULT
            paint.color = DARK_COLOR
            canvas.drawText(itemDateFormat.format(Date(exp.date)), 42f, y, paint)
            canvas.drawText(ellipsizeText(exp.title, paint, 172f), 112f, y, paint)
            canvas.drawText(ellipsizeText(exp.category, paint, 102f), 290f, y, paint)
            canvas.drawText(ellipsizeText(exp.paymentMethod, paint, 72f), 398f, y, paint)

            paint.color = PRIMARY_COLOR
            paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            paint.textAlign = Paint.Align.RIGHT
            canvas.drawText(String.format(Locale.US, "%s%.2f", currencySymbol, exp.amount), 553f, y, paint)
            paint.textAlign = Paint.Align.LEFT
            paint.typeface = Typeface.DEFAULT

            y += ROW_HEIGHT
        }

        // Grand Total Row at end of transactions table
        if (expenses.isNotEmpty()) {
            if (y + 24f > MAX_CONTENT_Y) {
                drawFooter(canvas, paint, periodTitle, pageNumber)
                pdfDoc.finishPage(page)
                pageNumber++
                page = startPage(pdfDoc, pageNumber)
                canvas = page.canvas
                y = drawContinuationHeader(canvas, paint, periodTitle, generatedDate)
            }

            paint.strokeWidth = 1f
            paint.color = DIVIDER_COLOR
            canvas.drawLine(MARGIN_LEFT, y - 4f, MARGIN_RIGHT, y - 4f, paint)
            y += 12f

            paint.textSize = 10.5f
            paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            paint.color = DARK_COLOR
            val label = "TOTAL (${expenses.size} transaction${if (expenses.size == 1) "" else "s"})"
            canvas.drawText(label, 42f, y, paint)

            paint.color = PRIMARY_COLOR
            paint.textAlign = Paint.Align.RIGHT
            canvas.drawText(String.format(Locale.US, "%s%.2f", currencySymbol, totalSpent), 553f, y, paint)
            paint.textAlign = Paint.Align.LEFT
        }

        drawFooter(canvas, paint, periodTitle, pageNumber)
        pdfDoc.finishPage(page)

        // Save File
        val reportsDir = File(context.cacheDir, "reports")
        if (!reportsDir.exists()) reportsDir.mkdirs()

        val safePeriod = sanitizePeriodForFilename(periodTitle)
        val fileName = "Expense_Report_${safePeriod}_${System.currentTimeMillis()}.pdf"
        val file = File(reportsDir, fileName)
        FileOutputStream(file).use { out ->
            pdfDoc.writeTo(out)
        }
        pdfDoc.close()
        return file
    }

    private fun startPage(pdfDoc: PdfDocument, pageNumber: Int): PdfDocument.Page {
        val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
        return pdfDoc.startPage(pageInfo)
    }

    private fun drawContinuationHeader(
        canvas: Canvas,
        paint: Paint,
        periodTitle: String,
        generatedDate: String
    ): Float {
        paint.color = PRIMARY_COLOR
        canvas.drawRect(0f, 0f, PAGE_WIDTH.toFloat(), 44f, paint)

        paint.color = Color.WHITE
        paint.textSize = 13f
        paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        canvas.drawText("Expense Tracker Report • $periodTitle", MARGIN_LEFT, 27f, paint)

        paint.textSize = 10f
        paint.typeface = Typeface.DEFAULT
        paint.textAlign = Paint.Align.RIGHT
        canvas.drawText("Generated: $generatedDate", MARGIN_RIGHT, 27f, paint)
        paint.textAlign = Paint.Align.LEFT

        return CONTINUATION_TOP_Y
    }

    private fun drawCategoryTableHeader(canvas: Canvas, paint: Paint, y: Float) {
        paint.textSize = 10f
        paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        paint.color = GRAY_COLOR
        canvas.drawText("CATEGORY", 40f, y, paint)
        canvas.drawText("AMOUNT", 240f, y, paint)
        canvas.drawText("SHARE (%)", 360f, y, paint)
        paint.strokeWidth = 1f
        paint.color = HEADER_BG
        canvas.drawLine(MARGIN_LEFT, y + 6f, MARGIN_RIGHT, y + 6f, paint)
    }

    private fun drawTransactionsTableHeader(canvas: Canvas, paint: Paint, y: Float) {
        paint.color = HEADER_BG
        canvas.drawRect(MARGIN_LEFT, y - 12f, MARGIN_RIGHT, y + 8f, paint)

        paint.color = DARK_COLOR
        paint.textSize = 9.5f
        paint.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        canvas.drawText("DATE", 42f, y, paint)
        canvas.drawText("DESCRIPTION", 112f, y, paint)
        canvas.drawText("CATEGORY", 290f, y, paint)
        canvas.drawText("PAYMENT", 398f, y, paint)
        paint.textAlign = Paint.Align.RIGHT
        canvas.drawText("AMOUNT", 553f, y, paint)
        paint.textAlign = Paint.Align.LEFT
    }

    private fun drawFooter(canvas: Canvas, paint: Paint, periodTitle: String, pageNumber: Int) {
        paint.strokeWidth = 1f
        paint.color = DIVIDER_COLOR
        canvas.drawLine(MARGIN_LEFT, FOOTER_LINE_Y, MARGIN_RIGHT, FOOTER_LINE_Y, paint)

        paint.textSize = 9f
        paint.typeface = Typeface.DEFAULT
        paint.color = GRAY_COLOR
        canvas.drawText("Expense Tracker • $periodTitle", MARGIN_LEFT, FOOTER_TEXT_Y, paint)

        paint.textAlign = Paint.Align.RIGHT
        canvas.drawText("Page $pageNumber", MARGIN_RIGHT, FOOTER_TEXT_Y, paint)
        paint.textAlign = Paint.Align.LEFT
    }

    internal fun ellipsizeText(text: String, paint: Paint, maxWidth: Float): String {
        if (text.isEmpty() || paint.measureText(text) <= maxWidth) return text
        val ellipsis = "..."
        val ellipsisWidth = paint.measureText(ellipsis)
        val available = (maxWidth - ellipsisWidth).coerceAtLeast(0f)
        val count = paint.breakText(text, true, available, null)
        return if (count > 0) text.substring(0, count) + ellipsis else ellipsis
    }

    internal fun sanitizePeriodForFilename(periodTitle: String): String {
        val cleaned = periodTitle.trim()
            .replace(Regex("[^A-Za-z0-9]+"), "_")
            .trim('_')
        return cleaned.ifEmpty { "Report" }
    }

    fun openOrSharePdf(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Expense Report")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share or View PDF Report"))
    }
}
