package com.sebas.mathpad.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DocsTest {
    // Tal cual lo guardaba la v0.0.3 (save() en app.js).
    private val web = """{"docs":[
        {"id":1726700000000.123,"name":"Taller 1","lines":[
            {"id":1,"rawText":"Resolver para x","type":"text"},
            {"id":2,"rawText":"3x=33","type":"math"},
            {"id":5,"rawText":"x=\\frac{33}{3}","type":"math"}],"counter":6},
        {"id":1726700000999.5,"name":"Ej ñandú θ","lines":[],"counter":1}],
        "activeDocId":1726700000999.5,"studentCode":"A07"}"""

    @Test fun lee_lo_de_la_web() {
        val s = parseState(web)!!
        assertEquals(listOf("Taller 1", "Ej ñandú θ"), s.docs.map { it.name })
        assertEquals("Ej ñandú θ", s.activeDoc.name)
        assertEquals("A07", s.studentCode)
        val l = s.docs[0].lines
        assertEquals(listOf(true, false, false), l.map { it.isText })
        assertEquals("x=\\frac{33}{3}", l[2].rawText)
        assertEquals(6, s.docs[0].counter)
    }

    @Test fun ida_y_vuelta() {
        val s = parseState(web)!!
        assertEquals(s, parseState(s.toJson()))
    }

    @Test fun ilegible_da_null() {
        listOf(null, "", "no json", "{}", "{\"docs\":[]}", "[1,2]").forEach { assertNull(it, parseState(it)) }
    }

    @Test fun campos_raros_no_rompen() {
        val s = parseState("""{"docs":[{"lines":[{"rawText":null},{"id":9}],"name":null,"counter":2}],
            "activeDocId":42,"studentCode":null}""")!!
        assertEquals("Procedimiento 1", s.activeDoc.name)     // activo inexistente: el primero
        assertEquals("", s.studentCode)                       // no «null»
        assertEquals(listOf("", ""), s.docs[0].lines.map { it.rawText })
        assertEquals(10, s.docs[0].counter)                   // nunca repite un id de línea
    }
}
