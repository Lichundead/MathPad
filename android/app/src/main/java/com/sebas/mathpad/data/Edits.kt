package com.sebas.mathpad.data

// Cambios sobre el estado, puros: cada uno devuelve un AppState nuevo. Siempre sobre
// el procedimiento activo, que es el único que se ve.

private fun AppState.withDoc(id: Double = activeDocId, f: (Doc) -> Doc) =
    copy(docs = docs.map { if (it.id == id) f(it) else it })

fun AppState.withLines(f: (List<Line>) -> List<Line>) = withDoc { it.copy(lines = f(it.lines)) }

// Línea nueva justo debajo de `afterId`, o al final si no hay. Devuelve también su id.
fun AppState.addLine(afterId: Int?, isText: Boolean): Pair<AppState, Int> {
    val doc = activeDoc
    val line = Line(doc.counter, "", isText)
    val at = doc.lines.indexOfFirst { it.id == afterId }.let { if (it < 0) doc.lines.size else it + 1 }
    val lines = doc.lines.toMutableList().apply { add(at, line) }
    return withDoc { it.copy(lines = lines, counter = it.counter + 1) } to line.id
}

fun AppState.setRaw(id: Int, raw: String) = withLines { ls -> ls.map { if (it.id == id) it.copy(rawText = raw) else it } }

fun AppState.toggleType(id: Int) = withLines { ls -> ls.map { if (it.id == id) it.copy(isText = !it.isText) else it } }

fun AppState.removeLine(id: Int) = withLines { ls -> ls.filter { it.id != id } }

// docId: deshacer devuelve la línea a su procedimiento aunque ya se esté viendo otro.
// El contador sube por encima de su id: tras «Vaciar» volvió a 1 y repetiría ids.
fun AppState.insertLine(line: Line, at: Int, docId: Double = activeDocId) = withDoc(docId) { d ->
    val l = if (d.lines.any { it.id == line.id }) line.copy(id = d.counter) else line
    d.copy(lines = d.lines.toMutableList().apply { add(at.coerceIn(0, size), l) }, counter = maxOf(d.counter, l.id + 1))
}

// Lo que la migración trae tarde se suma: nunca pisa lo que el estudiante ya escribió.
fun AppState.mergeLegacy(old: AppState) = copy(docs = docs + old.docs.filter { o -> docs.none { it.id == o.id } })

// Fuera de rango o sin movimiento: igual que estaba. La usan los botones y el arrastre.
fun <T> moveItem(list: List<T>, from: Int, to: Int): List<T> {
    if (from !in list.indices || to !in list.indices || from == to) return list
    return list.toMutableList().apply { add(to, removeAt(from)) }
}

fun AppState.moveLine(from: Int, to: Int) = withLines { moveItem(it, from, to) }

fun AppState.addDoc(name: String): AppState = newDoc(name).let { copy(docs = docs + it, activeDocId = it.id) }

fun AppState.renameDoc(name: String) = withDoc { it.copy(name = name) }

// Con un solo procedimiento no se borra: se vacía. Siempre queda uno donde escribir.
fun AppState.deleteDoc(): AppState {
    if (docs.size == 1) return withDoc { it.copy(lines = emptyList(), counter = 1) }
    val rest = docs.filter { it.id != activeDocId }
    return copy(docs = rest, activeDocId = rest[0].id)
}
