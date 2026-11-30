package com.example.buildingfexfrontend.finances.presentation

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import com.example.buildingfexfrontend.core.i18n.stringOf
import com.example.buildingfexfrontend.core.util.Dates
import com.example.buildingfexfrontend.finances.domain.FinanceReport
import java.io.OutputStream
import java.util.Locale

/** US08: renders a [FinanceReport] as an A4 PDF with Android's built-in PdfDocument. */
object FinanceReportPdf {

    private const val PAGE_WIDTH = 595 // A4 in PostScript points
    private const val PAGE_HEIGHT = 842
    private const val MARGIN = 40f
    private const val ROW_HEIGHT = 18f

    // Column x positions: resident, unit, status, pending, next payment.
    private val columns = floatArrayOf(MARGIN, 230f, 320f, 400f, 480f)

    private val titlePaint = paint(18f, bold = true)
    private val headerPaint = paint(10f, bold = true)
    private val bodyPaint = paint(10f)
    private val mutedPaint = paint(9f).apply { color = 0xFF666666.toInt() }

    fun write(report: FinanceReport, out: OutputStream) {
        val document = PdfDocument()
        try {
            var pageNumber = 0
            var page: PdfDocument.Page? = null
            var y = 0f

            fun canvas(): Canvas = page!!.canvas

            fun startPage() {
                page?.let { finishPage(document, it, pageNumber) }
                pageNumber++
                page = document.startPage(
                    PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create(),
                )
                y = MARGIN
            }

            fun tableHeader() {
                val titles = listOf("fin.pdf.col.resident", "fin.pdf.col.unit", "fin.pdf.col.status", "fin.pdf.col.pending", "fin.pdf.col.next")
                titles.forEachIndexed { i, key -> canvas().drawText(stringOf(key), columns[i], y, headerPaint) }
                y += 6f
                canvas().drawLine(MARGIN, y, PAGE_WIDTH - MARGIN, y, bodyPaint)
                y += ROW_HEIGHT - 4f
            }

            startPage()
            canvas().drawText(stringOf("fin.pdf.title"), MARGIN, y + 14f, titlePaint)
            y += 34f
            canvas().drawText(
                stringOf("fin.pdf.generated").replace("{date}", Dates.displayDate(report.generatedOn)),
                MARGIN, y, mutedPaint,
            )
            y += 24f

            val summary = listOf(
                stringOf("fin.pdf.base").replace("{amount}", Dates.currency(report.baseMonthlyExpense)),
                stringOf("fin.pdf.late").replace("{rate}", String.format(Locale.US, "%.1f", report.lateFeeRate * 100)),
                stringOf("fin.pdf.residents")
                    .replace("{n}", report.rows.size.toString())
                    .replace("{paid}", report.paidCount.toString())
                    .replace("{overdue}", report.overdueCount.toString()),
                stringOf("fin.pdf.totalPending").replace("{amount}", Dates.currency(report.totalPending)),
            )
            summary.forEach {
                canvas().drawText(it, MARGIN, y, bodyPaint)
                y += ROW_HEIGHT
            }
            y += 12f
            tableHeader()

            report.rows.forEach { row ->
                if (y > PAGE_HEIGHT - MARGIN - ROW_HEIGHT) {
                    startPage()
                    tableHeader()
                }
                val cells = listOf(
                    row.name.ellipsize(32),
                    stringOf("fin.pdf.unit").replace("{floor}", row.floor).replace("{dept}", row.department),
                    statusLabel(row.status),
                    Dates.currency(row.pendingAmount),
                    row.nextPaymentDate?.let(Dates::displayDate) ?: "-",
                )
                cells.forEachIndexed { i, text -> canvas().drawText(text, columns[i], y, bodyPaint) }
                y += ROW_HEIGHT
            }

            page?.let { finishPage(document, it, pageNumber) }
            document.writeTo(out)
        } finally {
            document.close()
        }
    }

    private fun finishPage(document: PdfDocument, page: PdfDocument.Page, number: Int) {
        page.canvas.drawText(
            stringOf("fin.pdf.page").replace("{n}", number.toString()),
            MARGIN, PAGE_HEIGHT - MARGIN / 2, mutedPaint,
        )
        document.finishPage(page)
    }

    private fun statusLabel(status: String): String = stringOf(
        when (status) {
            "Overdue" -> "fin.chip.overdue"
            "Paid" -> "fin.chip.paid"
            "None" -> "fin.chip.none"
            else -> "fin.chip.pending"
        },
    )

    private fun String.ellipsize(max: Int): String = if (length <= max) this else take(max - 1) + "…"

    private fun paint(size: Float, bold: Boolean = false) = Paint().apply {
        textSize = size
        isAntiAlias = true
        isFakeBoldText = bold
    }
}
