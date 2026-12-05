package com.sebas.mathpad.export

import com.sebas.mathpad.data.Doc
import com.sebas.mathpad.data.Line
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// Portado de check.mjs (secciones 5, 12, 13 y 15): mismas entradas, mismas salidas.
class ExportTest {
    private val ilegales = Regex("[/\\\\:*?\"<>|\\u0000-\\u001f]")

    @Test fun nombres_de_archivo() {
        listOf("a/b", "a\\b", "a:b", "a*b", "a?b", "a\"b", "a<b", "a>b", "a|b", "a\nb", "a\tb")
            .forEach { assertFalse(it, ilegales.containsMatchIn(sanitizeFilePart(it))) }
        assertEquals("A1B2", sanitizeFilePart("  A1/B2  "))
        assertEquals("nombre", sanitizeFilePart("nombre..."))
        assertEquals("", sanitizeFilePart(null))
        // Puntos finales seguidos de espacios: antes quedaba «Tarea.» y el archivo «Tarea..pdf».
        assertEquals("Tarea", sanitizeFilePart("Tarea. "))
        assertEquals("a", sanitizeFilePart("a . . ."))
        assertEquals("A1 - Tarea.pdf", buildExportName("A1", "Tarea. ", "pdf", "2026-12-05"))

        assertEquals("A1 - Taller.pdf", buildExportName("A1", "Taller", "pdf", "2026-09-19"))
        assertEquals("Taller.pdf", buildExportName("", "Taller", "pdf", "2026-09-19"))
        assertEquals("A1.pdf", buildExportName("A1", "", "pdf", "2026-09-19"))
        assertEquals("MathPad 2026-09-19.pdf", buildExportName("", "", "pdf", "2026-09-19"))
        assertEquals("MathPad 2026-09-19.pdf", buildExportName(" / ", " \\ ", "pdf", "2026-09-19"))

        val largo = buildExportName("á".repeat(200), "é".repeat(200), "pdf", "2026-09-19")
        assertTrue(largo.toByteArray().size <= 255)
        assertTrue(largo.endsWith(".pdf"))
        assertFalse(ilegales.containsMatchIn(largo))
    }

    @Test fun numerados() {
        assertEquals("A07 - 4 procedimientos.md", numberedName("A07 - 4 procedimientos.md", 1))
        assertEquals("A07 - 4 procedimientos (2).md", numberedName("A07 - 4 procedimientos.md", 2))
        assertEquals("v1.2 - Ej (3).pdf", numberedName("v1.2 - Ej.pdf", 3))
        val repetido = numberedName(buildExportName("á".repeat(200), "é".repeat(200), "pdf", "2026-09-19"), 12)
        assertTrue(repetido.toByteArray().size <= 255)
        assertTrue(repetido.endsWith(" (12).pdf"))
    }

    @Test fun recorte_no_parte_emojis() {
        assertEquals("a", truncateBytes("a😀", 4))      // el emoji ocupa 4 bytes: fuera entero
    }

    private var n = 0
    private fun l(raw: String, text: Boolean = false) = Line(++n, raw, text)
    private fun doc(name: String, vararg lines: Line) = Doc(n.toDouble(), name, lines.toList(), 1)

    private val lote = listOf(
        doc("Ej 1", l("Resolver la ecuación para x", true), l("3x = 33"), l(""), l("x = \\frac{33}{11}")),
        doc("Borrador", l(""), l("  ")),
        doc("Ej 2", l("y=1")),
        doc("Ej ñandú θ", l("el ángulo θ", true), l("\\sqrt{2}")),
        doc("Ej 4", l("z=0")),
    )

    @Test fun elegidos_en_orden_y_sin_vacios() {
        val nombres = { d: List<Doc> -> d.joinToString("|") { it.name } }
        assertEquals("Ej 1|Ej 2|Ej ñandú θ|Ej 4", nombres(docsToExport(lote, listOf(0, 1, 2, 3, 4))))
        assertEquals("Ej 1|Ej ñandú θ|Ej 4", nombres(docsToExport(lote, listOf(4, 0, 3))))
        assertEquals(0, docsToExport(lote, emptyList()).size)
    }

    @Test fun texto_para_la_ia() {
        assertEquals(
            "[Línea 1] (Texto): Resolver la ecuación para x\n[Línea 2] (Ecuación): $$ 3x = 33 $$\n[Línea 4] (Ecuación): $$ x = \\frac{33}{11} $$",
            promptLines(lote[0].lines).joinToString("\n"))
        assertTrue(promptText(lote[2].lines, " A07 ").startsWith("Estudiante: A07\n\n[Línea 1]"))
        assertFalse(promptText(lote[2].lines, "").contains("Estudiante"))
    }

    @Test fun markdown_igual_que_la_web() {
        val todos = docsToExport(lote, lote.indices.toList())
        val md = buildMarkdown(todos, "18737", "2026-10-13")
        assertTrue(md.startsWith("# MathPad — Estudiante 18737\nFecha: 2026-10-13\n"))
        assertTrue(md.contains("\n## 1. Ej 1\n\n1. Resolver la ecuación para x\n2. \$\$3x = 33\$\$\n4. \$\$x = \\frac{33}{11}\$\$\n"))
        assertTrue(md.contains("1. el ángulo θ\n2. $$\\sqrt{2}$$"))
        assertEquals(todos.map { it.name }, Regex("^## \\d+\\. (.*)$", RegexOption.MULTILINE).findAll(md).map { it.groupValues[1] }.toList())
        todos.flatMap { it.lines }.filter { it.hasText }
            .forEach { assertTrue(it.rawText, md.contains(if (it.isText) it.rawText else "$$${it.rawText}$$")) }
        assertTrue(buildMarkdown(todos, "", "2026-10-13").startsWith("# MathPad\n"))
        assertEquals("varios", "2 procedimientos.md", exportName("", todos.take(2), "md", "x"))
    }
}
