package com.sebas.mathpad.export

import com.sebas.mathpad.data.Doc
import com.sebas.mathpad.data.Line

// Lo que sale de la app, igual que en la versión web (mismos nombres, mismo
// Markdown): la profesora y su IA no deben notar el cambio.

// Un nombre de archivo no lleva separadores de ruta ni caracteres de control.
// Se quitan también los puntos finales, que Windows descarta en silencio.
fun sanitizeFilePart(value: String?): String = (value ?: "")
    .replace(Regex("[/\\\\:*?\"<>|]"), "")
    .replace(Regex("[\\u0000-\\u001f\\u007f]"), " ")
    .replace(Regex("\\s+"), " ")
    .replace(Regex("[.\\s]+$"), "")     // «Tarea. » también: puntos y espacios del final, juntos
    .trim()

// En bytes, no en caracteres: una vocal con tilde ocupa dos en UTF-8 y el límite de
// ~255 de los sistemas de archivos se mide en bytes. Corta por puntos de código.
fun truncateBytes(text: String, maxBytes: Int): String {
    var out = text
    while (out.toByteArray().size > maxBytes && out.isNotEmpty()) out = out.substring(0, out.offsetByCodePoints(out.length, -1))
    return out.trim()
}

// «codigo - nombre.ext». Si falta una parte se usa la otra; si faltan las dos, la fecha.
fun buildExportName(code: String, docName: String, ext: String, today: String): String {
    val base = listOf(sanitizeFilePart(code), sanitizeFilePart(docName)).filter { it.isNotEmpty() }
        .joinToString(" - ").ifEmpty { "MathPad $today" }
    return truncateBytes(base, 255 - ext.length - 1) + ".$ext"
}

// «nombre (2).ext» para no pisar lo guardado antes, sin pasar de 255 bytes.
fun numberedName(fileName: String, n: Int): String {
    if (n == 1) return fileName
    val dot = fileName.lastIndexOf('.')
    val tail = " ($n)" + fileName.substring(dot)
    return truncateBytes(fileName.substring(0, dot), 255 - tail.toByteArray().size) + tail
}

// Uno solo: su nombre. Varios: «N procedimientos»; el código ya dice de quién son.
fun exportName(code: String, docs: List<Doc>, ext: String, today: String) =
    buildExportName(code, if (docs.size == 1) docs[0].name else "${docs.size} procedimientos", ext, today)

// Un renglón por línea con contenido, con el número del editor (cuenta las vacías).
fun promptLines(lines: List<Line>): List<String> = lines.mapIndexedNotNull { i, l ->
    if (!l.hasText) null
    else if (l.isText) "[Línea ${i + 1}] (Texto): ${l.rawText}"
    else "[Línea ${i + 1}] (Ecuación): $$ ${l.rawText} $$"
}

// «Copiar para la IA»: el procedimiento activo en texto plano.
fun promptText(lines: List<Line>, code: String): String =
    (if (code.isNotBlank()) "Estudiante: ${code.trim()}\n\n" else "") + promptLines(lines).joinToString("") { "$it\n" }

// Los elegidos (índices), en el orden de la lista y sin los vacíos.
fun docsToExport(docs: List<Doc>, picked: Collection<Int>): List<Doc> =
    docs.filterIndexed { i, d -> i in picked && promptLines(d.lines).isNotEmpty() }

// Un archivo por estudiante para la IA: el LaTeX literal entre $$ y el texto tal cual.
fun buildMarkdown(docs: List<Doc>, code: String, today: String): String {
    val out = mutableListOf(if (code.isNotBlank()) "# MathPad — Estudiante ${code.trim()}" else "# MathPad", "Fecha: $today")
    docs.forEachIndexed { i, doc ->
        out += listOf("", "## ${i + 1}. ${doc.name}", "")
        doc.lines.forEachIndexed { j, l ->
            if (l.hasText) out += "${j + 1}. " + if (l.isText) l.rawText else "$$${l.rawText}$$"
        }
    }
    return out.joinToString("\n") + "\n"
}

// Dónde va cada fila de un procedimiento en el PDF: página (0 = la del título), y y escala.
// Las filas no se parten: la que no cabe pasa a la página siguiente. Pero si la página aún
// no tiene ninguna fila, se encoge para caber en lo que queda: el título nunca queda solo.
data class Placement(val page: Int, val y: Float, val scale: Float)

fun placeRows(heights: List<Float>, firstY: Float, top: Float, bottom: Float): List<Placement> {
    var page = 0
    var y = firstY
    var empty = true
    return heights.map { h ->
        if (!empty && y + h > bottom) { page++; y = top; empty = true }
        val s = minOf(1f, (bottom - y) / h)
        Placement(page, y, s).also { y += h * s; empty = false }
    }
}
