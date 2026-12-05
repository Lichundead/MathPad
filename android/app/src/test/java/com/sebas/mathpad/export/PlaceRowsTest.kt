package com.sebas.mathpad.export

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaceRowsTest {
    // Página de 0 a 100; el título ocupa hasta 20.
    private fun place(vararg h: Float) = placeRows(h.toList(), firstY = 20f, top = 0f, bottom = 100f)

    @Test fun caben_en_la_primera() {
        assertEquals(listOf(Placement(0, 20f, 1f), Placement(0, 50f, 1f)), place(30f, 30f))
    }

    @Test fun la_que_no_cabe_pasa_entera_a_la_siguiente() {
        assertEquals(listOf(Placement(0, 20f, 1f), Placement(1, 0f, 1f)), place(60f, 50f))
    }

    // Revisión: una primera fila muy alta dejaba el título solo en su página.
    @Test fun primera_fila_enorme_se_encoge_bajo_el_titulo() {
        assertEquals(listOf(Placement(0, 20f, 0.4f)), place(200f))
    }

    @Test fun fila_enorme_tras_otras_va_a_pagina_nueva_y_se_encoge_a_ella() {
        assertEquals(listOf(Placement(0, 20f, 1f), Placement(1, 0f, 0.5f)), place(30f, 200f))
    }
}
