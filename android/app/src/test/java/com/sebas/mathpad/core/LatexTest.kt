package com.sebas.mathpad.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LatexTest {
    private fun roundTrip(s: String) = writeLatex(parseLatex(s))

    @Test fun lo_del_teclado_vuelve_igual() {
        listOf(
            "\\frac{1}{2}", "x^{2}+y_{1}", "x_{1}^{2}", "\\sqrt[3]{x}", "\\sqrt{x+1}",
            "\\begin{cases}x+y=1\\\\x-y=2\\end{cases}", "\\left(x+1\\right)", "\\pi x",
            "3\\cdot4\\div2", "\\alpha+\\Omega", "a\\;b", "x=\\frac{-b\\pm\\sqrt{b^{2}-4ac}}{2a}"
        ).forEach { assertEquals(it, roundTrip(it)) }
    }

    @Test fun lo_de_mathlive_se_normaliza() {
        assertEquals("x^{2}", roundTrip("x^2"))
        assertEquals("\\frac{1}{2}", roundTrip("\\frac12"))
        assertEquals("\\frac{}{2}", roundTrip("\\frac{\\placeholder{}}{2}"))
        assertEquals("\\sqrt{x}", roundTrip("\\sqrt{ x }"))
        assertEquals("\\left(x\\right)", roundTrip("\\mleft(x\\mright)"))
        assertEquals("\\left(x\\right.", roundTrip("\\left(x\\right."))
        assertEquals("\\frac{}{}", roundTrip("\\frac{#?}{#?}"))
    }

    @Test fun lo_desconocido_queda_literal() {
        listOf(
            "\\operatorname{sen}(x)+\\text{hola  mundo}",
            "\\mathrm{d}x",
            "\\int_{0}^{1}x",            // \int no está en el teclado: Raw, y el resto sigue
            "\\overline{AB}"
        ).forEach { assertEquals(it, roundTrip(it)) }
    }

    @Test fun lo_roto_no_se_pierde() {
        listOf("\\frac{1}{", "}x{", "\\begin{matrix}1\\end{matrix}", "\\left(x", "x^")
            .forEach {
                val r = parseLatex(it)
                assertEquals(listOf<Node>(Raw(it)), r.items)
                assertEquals(it, writeLatex(r))
            }
    }

    // Revisión #4: las llaves agrupan; quitarlas cambia la matemática.
    @Test fun grupos_se_conservan() {
        listOf("{a+b}^{2}", "{}^{14}C", "x^{{a}}").forEach { assertEquals(it, roundTrip(it)) }
        assertTrue(parseLatex("{a+b}^{2}").items[0] is Group)
    }

    @Test fun vacio() {
        assertTrue(parseLatex("").items.isEmpty())
        assertEquals("", roundTrip("   "))
    }

    @Test fun leer_lo_escrito_da_el_mismo_arbol() {
        listOf("x^2_1", "\\frac12+\\sqrt[n]{\\frac{a}{b}}", "\\mleft[x\\mright]", "\\sin x", "\\text{á} ñ")
            .forEach { val once = parseLatex(it); assertEquals(once, parseLatex(writeLatex(once))) }
    }

    // Salida real de MathLive 0.110 en la v0.0.2 (emulador, teclas de index.html).
    private val mathlive = listOf(
        "x^{2+3x=0}", "\\frac12", "\\frac{\\placeholder{}}{\\placeholder{}}", "\\sqrt{x+1}",
        "\\sqrt[3]{27}", "x_{1\\cdot y\\div2}", "\\begin{cases}x+y=1\\\\ x-y=2\\end{cases}",
        "(x+1)^2", "sin(x)", "\\pi r^{2;áñ}", "\\alpha+\\Omega\\theta", "2.5\\cdot10^{-3}", "(x"
    )

    @Test fun mathlive_real_se_entiende_entero() {
        fun raws(r: Row): List<Raw> = r.items.flatMap { n -> (if (n is Raw) listOf(n) else emptyList()) + n.rows.flatMap(::raws) }
        mathlive.forEach {
            val once = parseLatex(it)
            assertEquals("no debería quedar nada sin entender en $it", emptyList<Raw>(), raws(once))
            assertEquals(once, parseLatex(writeLatex(once)))
        }
    }

    @Test fun simbolos() {
        assertEquals(Glyph("π", Kind.Var), glyphOf("\\pi"))
        assertEquals(Kind.Fn, glyphOf("\\sin").kind)
        assertEquals(Glyph("−", Kind.Bin), glyphOf("-"))
        assertEquals(Kind.Space, glyphOf("\\;").kind)
        assertEquals(Kind.Var, glyphOf("ñ").kind)
    }
}
