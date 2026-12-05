package com.sebas.mathpad.export

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.StaticLayout
import android.text.TextPaint
import com.sebas.mathpad.core.parseLatex
import com.sebas.mathpad.data.Doc
import com.sebas.mathpad.data.Line
import com.sebas.mathpad.render.Colors
import com.sebas.mathpad.render.MathFonts
import com.sebas.mathpad.render.layoutFormula
import java.io.ByteArrayOutputStream

// PDF y PNG con el mismo motor que la pantalla. Lo que se ve es lo que se entrega.

private val INK = Color.rgb(17, 24, 39)
private val GRAY = Color.rgb(107, 114, 128)
private val COLORS = Colors(INK, Color.rgb(156, 163, 175), GRAY)

// Una fila lista para pintar: su alto y cómo dibujarla desde (x, arriba).
private class Block(val h: Float, val draw: (Canvas, Float, Float) -> Unit)

// Una fila por línea con contenido, con el número del editor. Una fórmula más ancha
// que la hoja se encoge hasta caber; el texto se parte en renglones.
private fun blocks(lines: List<Line>, fonts: MathFonts, em: Float, width: Float): List<Block> {
    val pad = em * 0.35f
    val numW = em * 2.2f
    val avail = width - numW
    val num = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = em * 0.75f; color = GRAY }
    val body = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = em * 0.8f; color = INK }
    return lines.mapIndexedNotNull { i, l ->
        if (!l.hasText) return@mapIndexedNotNull null
        val n = "${i + 1}."
        if (l.isText) {
            val sl = StaticLayout.Builder.obtain(l.rawText, 0, l.rawText.length, body, avail.toInt()).build()
            Block(sl.height + pad * 2) { c, x, top ->
                c.drawText(n, x, top + pad + sl.getLineBaseline(0), num)
                c.save(); c.translate(x + numW, top + pad); sl.draw(c); c.restore()
            }
        } else {
            val f = layoutFormula(parseLatex(l.rawText), fonts, em, COLORS)
            val s = minOf(1f, avail / f.width)
            Block((f.ascent + f.descent) * s + pad * 2) { c, x, top ->
                c.drawText(n, x, top + pad + f.ascent * s, num)
                c.save(); c.translate(x + numW, top + pad); c.scale(s, s); f.draw(c, 0f, f.ascent); c.restore()
            }
        }
    }
}

private const val PAGE_W = 595f       // A4 en puntos
private const val PAGE_H = 842f
private const val MARGIN = 36f

// Cada procedimiento en página nueva, con su nombre, y el código del estudiante
// arriba de todas: las hojas sueltas de 33 estudiantes se mezclan. Las filas no se
// parten entre páginas; una sola fila más alta que la hoja se encoge hasta caber.
fun renderPdf(docs: List<Doc>, code: String, fonts: MathFonts): ByteArray {
    val pdf = PdfDocument()
    val title = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD; textSize = 14f; color = INK }
    val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 9f; color = GRAY; textAlign = Paint.Align.RIGHT }
    val width = PAGE_W - MARGIN * 2
    var page: PdfDocument.Page? = null
    var y = 0f

    fun newPage() {
        page?.let(pdf::finishPage)
        val p = pdf.startPage(PdfDocument.PageInfo.Builder(PAGE_W.toInt(), PAGE_H.toInt(), (pdf.pages.size + 1)).create())
        if (code.isNotBlank()) p.canvas.drawText("Estudiante: ${code.trim()}", PAGE_W - MARGIN, MARGIN / 2 + 3f, small)
        page = p
        y = MARGIN
    }

    docs.forEach { doc ->
        newPage()
        val t = StaticLayout.Builder.obtain(doc.name, 0, doc.name.length, title, width.toInt()).build()
        page!!.canvas.let { c -> c.save(); c.translate(MARGIN, y); t.draw(c); c.restore() }
        y += t.height + 8f
        blocks(doc.lines, fonts, 14f, width).forEach { b ->
            val room = PAGE_H - MARGIN * 2
            val s = minOf(1f, room / b.h)
            if (y + b.h * s > PAGE_H - MARGIN) newPage()
            val c = page!!.canvas
            c.save(); c.translate(MARGIN, y); c.scale(s, s); b.draw(c, 0f, 0f); c.restore()
            y += b.h * s
        }
    }
    page?.let(pdf::finishPage)
    return ByteArrayOutputStream().also { pdf.writeTo(it); pdf.close() }.toByteArray()
}

// El procedimiento activo como imagen, para mandarlo por WhatsApp.
// shortcut: un procedimiento muy largo da un bitmap muy alto (≈2 MB por cada 10 líneas en RGB_565); partirlo en varias imágenes si algún móvil se queda sin memoria.
fun renderPng(doc: Doc, fonts: MathFonts): ByteArray {
    val w = 1080f
    val margin = 48f
    val rows = blocks(doc.lines, fonts, 44f, w - margin * 2)
    val h = margin * 2 + rows.sumOf { it.h.toDouble() }.toFloat()
    val bmp = Bitmap.createBitmap(w.toInt(), h.toInt(), Bitmap.Config.RGB_565)
    val c = Canvas(bmp)
    c.drawColor(Color.WHITE)
    var y = margin
    rows.forEach { it.draw(c, margin, y); y += it.h }
    return ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it); bmp.recycle() }.toByteArray()
}
