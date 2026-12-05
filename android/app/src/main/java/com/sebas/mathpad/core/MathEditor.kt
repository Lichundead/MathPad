package com.sebas.mathpad.core

// Edición de una fórmula con cursor: una fila y una posición dentro de ella.
// Cada tecla del teclado es una plantilla LaTeX («\frac{#?}{#?}»); los #? son huecos.
class MathEditor(latex: String) {
    val root: Row = parseLatex(latex)
    var row: Row = root
        private set
    var index: Int = root.items.size
        private set

    fun latex(): String = writeLatex(root)

    fun insert(template: String) {
        val nodes = parseLatex(template).items
        row.items.addAll(index, nodes)
        index += nodes.size
        // Al primer hueco: tras «\frac» se escribe ya en el numerador.
        nodes.firstNotNullOfOrNull { firstEmpty(it) }?.let { row = it; index = 0 }
    }

    fun right() {
        if (index < row.items.size) {
            val n = row.items[index]
            if (n.rows.isEmpty()) index++ else { row = n.rows.first(); index = 0 }
            return
        }
        val loc = locate(row) ?: return
        val k = loc.node.rows.indexOfFirst { it === row }
        if (k + 1 < loc.node.rows.size) { row = loc.node.rows[k + 1]; index = 0 }
        else { row = loc.outer; index = loc.at + 1 }
    }

    fun left() {
        if (index > 0) {
            val n = row.items[index - 1]
            if (n.rows.isEmpty()) index-- else { row = n.rows.last(); index = row.items.size }
            return
        }
        val loc = locate(row) ?: return
        val k = loc.node.rows.indexOfFirst { it === row }
        if (k > 0) { row = loc.node.rows[k - 1]; index = row.items.size }
        else { row = loc.outer; index = loc.at }
    }

    // Borra lo anterior. Una estructura con contenido no se borra de golpe: se entra
    // en ella, como en MathLive. Vacía, sí.
    fun backspace() {
        if (index > 0) {
            val n = row.items[index - 1]
            if (n.rows.all { it.items.isEmpty() }) { row.items.removeAt(index - 1); index-- } else left()
            return
        }
        val loc = locate(row) ?: return
        if (loc.node.rows.all { it.items.isEmpty() }) {
            loc.outer.items.removeAt(loc.at)
            row = loc.outer
            index = loc.at
        } else left()
    }

    private class Loc(val outer: Row, val at: Int, val node: Node)

    // Por identidad (===): dos filas vacías son iguales para equals.
    private fun locate(target: Row, r: Row = root): Loc? {
        r.items.forEachIndexed { i, n ->
            n.rows.forEach { c ->
                if (c === target) return Loc(r, i, n)
                locate(target, c)?.let { return it }
            }
        }
        return null
    }

    private fun firstEmpty(n: Node): Row? =
        n.rows.firstOrNull { it.items.isEmpty() }
            ?: n.rows.firstNotNullOfOrNull { r -> r.items.firstNotNullOfOrNull { firstEmpty(it) } }
}
