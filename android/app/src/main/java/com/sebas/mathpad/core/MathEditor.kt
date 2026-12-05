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
        val script = nodes.singleOrNull() as? Script
        val prev = row.items.getOrNull(index - 1) as? Script
        if (script != null && prev != null) {
            val sup = script.sup != null
            if (if (sup) prev.sup == null else prev.sub == null) {
                // «x_{1}» + potencia: un solo nodo, «x_{1}^{2}». Se entra al hueco nuevo.
                val merged = Script(prev.sup ?: script.sup, prev.sub ?: script.sub)
                row.items[index - 1] = merged
                row = (if (sup) merged.sup else merged.sub)!!
                index = 0
                return
            }
            // Ese hueco ya está lleno: «x^{2}^{3}» no es LaTeX. Se agrupa la base, «{x^{2}}^{3}».
            val start = maxOf(0, index - 2)
            val group = Group(Row(row.items.subList(start, index).toMutableList()))
            repeat(index - start) { row.items.removeAt(start) }
            row.items.add(start, group)
            index = start + 1
        }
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
            when {
                // Lo que el motor no entiende se borra de a un carácter, nunca entero de golpe.
                n is Raw && n.latex.codePointCount(0, n.latex.length) > 1 ->
                    row.items[index - 1] = Raw(n.latex.substring(0, n.latex.offsetByCodePoints(n.latex.length, -1)))
                n.rows.all { it.items.isEmpty() } -> { row.items.removeAt(index - 1); index-- }
                else -> left()
            }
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
