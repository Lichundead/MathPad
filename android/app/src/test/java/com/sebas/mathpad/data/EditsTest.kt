package com.sebas.mathpad.data

import org.junit.Assert.assertEquals
import org.junit.Test

class EditsTest {
    private fun ids(s: AppState) = s.activeDoc.lines.map { it.id }

    @Test fun linea_nueva_va_debajo_de_la_activa() {
        var s = emptyState()
        val (s1, a) = s.addLine(null, false); s = s1
        val (s2, b) = s.addLine(null, false); s = s2
        val (s3, c) = s.addLine(a, true); s = s3
        assertEquals(listOf(a, c, b), ids(s))
        assertEquals(true, s.activeDoc.lines[1].isText)
        assertEquals(4, s.activeDoc.counter)
    }

    @Test fun ids_nunca_se_repiten_tras_borrar() {
        var s = emptyState()
        repeat(3) { s = s.addLine(null, false).first }
        s = s.removeLine(3)
        val (s2, id) = s.addLine(null, false)
        assertEquals(4, id)
        assertEquals(listOf(1, 2, 4), ids(s2))
    }

    @Test fun deshacer_borrado_vuelve_a_su_sitio() {
        var s = emptyState()
        repeat(3) { s = s.addLine(null, false).first }
        val line = s.activeDoc.lines[1]
        s = s.removeLine(line.id).insertLine(line, 1)
        assertEquals(listOf(1, 2, 3), ids(s))
    }

    @Test fun deshacer_vuelve_a_su_procedimiento_aunque_se_vea_otro() {
        var s = emptyState().addLine(null, false).first.setRaw(1, "x")
        val first = s.activeDocId
        val line = s.activeDoc.lines[0]
        s = s.removeLine(1).addDoc("Otro")
        s = s.insertLine(line, 0, first)
        assertEquals(listOf("x"), s.docs.first { it.id == first }.lines.map { it.rawText })
        assertEquals(0, s.activeDoc.lines.size)
    }

    // Revisión #1: vaciar y luego deshacer dejaba dos líneas con el mismo id.
    @Test fun deshacer_tras_vaciar_no_repite_ids() {
        var s = emptyState()
        repeat(5) { s = s.addLine(null, false).first }
        val line = s.activeDoc.lines[4]
        s = s.removeLine(line.id).deleteDoc().insertLine(line, 0)
        repeat(5) { s = s.addLine(null, false).first }
        val ids = s.activeDoc.lines.map { it.id }
        assertEquals(ids.distinct(), ids)
    }

    // Revisión #3: lo migrado tarde se suma, sin pisar lo que el estudiante ya escribió.
    @Test fun migracion_tardia_suma_sin_pisar() {
        val now = emptyState().addLine(null, false).first.setRaw(1, "nuevo")
        val old = emptyState().renameDoc("Viejo").let { it.copy(docs = it.docs + now.docs) }   // uno repetido
        val merged = now.mergeLegacy(old)
        assertEquals(listOf("Procedimiento 1", "Viejo"), merged.docs.map { it.name })
        assertEquals("nuevo", merged.activeDoc.lines[0].rawText)
        assertEquals(now.activeDocId, merged.activeDocId, 0.0)
    }

    @Test fun mover() {
        assertEquals(listOf("b", "a", "c"), moveItem(listOf("a", "b", "c"), 0, 1))
        assertEquals(listOf("b", "c", "a"), moveItem(listOf("a", "b", "c"), 0, 2))
        assertEquals(listOf("a", "c", "b"), moveItem(listOf("a", "b", "c"), 2, 1))
        assertEquals(listOf("a", "b"), moveItem(listOf("a", "b"), 0, 5))
        assertEquals(listOf("a", "b"), moveItem(listOf("a", "b"), -1, 0))
    }

    @Test fun solo_cambia_el_procedimiento_activo() {
        var s = emptyState().addLine(null, false).first.setRaw(1, "x")
        val first = s.activeDocId
        s = s.addDoc("Otro").addLine(null, false).first.setRaw(1, "y")
        assertEquals("Otro", s.activeDoc.name)
        assertEquals("x", s.docs.first { it.id == first }.lines[0].rawText)
        assertEquals("y", s.activeDoc.lines[0].rawText)
    }

    @Test fun borrar_el_unico_lo_vacia() {
        val s = emptyState().addLine(null, false).first.deleteDoc()
        assertEquals(1, s.docs.size)
        assertEquals(0, s.activeDoc.lines.size)
        val t = emptyState().addDoc("B").deleteDoc()
        assertEquals(listOf("Procedimiento 1"), t.docs.map { it.name })
    }
}
