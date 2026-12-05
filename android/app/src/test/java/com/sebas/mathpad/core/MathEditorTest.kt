package com.sebas.mathpad.core

import org.junit.Assert.assertEquals
import org.junit.Test

class MathEditorTest {
    private fun MathEditor.type(vararg keys: String) = apply { keys.forEach { insert(it) } }

    @Test fun fraccion_se_llena_por_huecos() {
        val e = MathEditor("").type("\\frac{#?}{#?}", "1")
        e.right()
        e.type("2")
        e.right()
        e.type("+", "x")
        assertEquals("\\frac{1}{2}+x", e.latex())
    }

    @Test fun potencia_y_salida() {
        val e = MathEditor("").type("x", "^{#?}", "2")
        e.right()
        e.type("=", "4")
        assertEquals("x^{2}=4", e.latex())
    }

    @Test fun empieza_al_final_de_lo_guardado() {
        assertEquals("\\sqrt{2}+1", MathEditor("\\sqrt{2}").type("+", "1").latex())
    }

    @Test fun borrar_entra_en_la_estructura_y_luego_la_quita() {
        val e = MathEditor("\\sqrt{2}")
        e.backspace()                       // entra: no se pierde el 2 de golpe
        assertEquals("\\sqrt{2}", e.latex())
        e.backspace()                       // borra el 2
        assertEquals("\\sqrt{}", e.latex())
        e.backspace()                       // vacía: se va
        assertEquals("", e.latex())
        e.backspace()                       // al principio de todo: nada
        assertEquals("", e.latex())
    }

    @Test fun borrar_al_inicio_de_un_hueco_con_hermanos_llenos_retrocede() {
        val e = MathEditor("").type("\\frac{#?}{#?}", "1")
        e.right()                           // denominador vacío, numerador con 1
        e.backspace()                       // no borra la fracción: vuelve al numerador
        assertEquals("\\frac{1}{}", e.latex())
        e.type("0")
        assertEquals("\\frac{10}{}", e.latex())
    }

    @Test fun flechas_recorren_todo_y_vuelven() {
        val e = MathEditor("a\\sqrt[3]{x}b")
        repeat(20) { e.left() }
        e.type("(")
        repeat(20) { e.right() }
        e.type(")")
        assertEquals("(a\\sqrt[3]{x}b)", e.latex())
    }

    @Test fun sistema() {
        val e = MathEditor("").type("\\begin{cases} #? \\\\ #? \\end{cases}", "x", "=", "1")
        e.right()
        e.type("y", "=", "2")
        assertEquals("\\begin{cases}x=1\\\\y=2\\end{cases}", e.latex())
    }

    // Revisión #2: un ⌫ no puede borrar de golpe una fórmula que el motor no entiende.
    @Test fun borrar_lo_desconocido_va_de_a_un_caracter() {
        val e = MathEditor("\\mathbb{R}x+\\begin{pmatrix}1\\end{pmatrix}")
        e.backspace()
        assertEquals("\\mathbb{R}x+\\begin{pmatrix}1\\end{pmatrix", e.latex())
    }

    // Revisión #6: x^{2}^{3} no es LaTeX válido.
    @Test fun dos_potencias_seguidas_dan_latex_valido() {
        val e = MathEditor("").type("x", "^{#?}", "2")
        e.right()
        e.type("^{#?}", "3")
        assertEquals("{x^{2}}^{3}", e.latex())
    }

    @Test fun subindice_y_potencia_se_juntan() {
        val e = MathEditor("").type("x", "_{#?}", "1")
        e.right()
        e.type("^{#?}", "2")
        assertEquals("x_{1}^{2}", e.latex())
    }

    @Test fun linea_rota_se_puede_ampliar_sin_perderla() {
        val e = MathEditor("\\frac{1}{")
        e.type("+", "1")
        assertEquals("\\frac{1}{+1", e.latex())
    }
}
