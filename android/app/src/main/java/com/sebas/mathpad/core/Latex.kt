package com.sebas.mathpad.core

// Árbol de una fórmula. Solo el subconjunto que el teclado puede escribir; lo demás
// viaja como Raw, intacto, para no perder nada de lo que guardó MathLive.
sealed interface Node {
    val rows: List<Row> get() = emptyList()
}

data class Row(val items: MutableList<Node> = mutableListOf())
data class Sym(val text: String) : Node
data class Raw(val latex: String) : Node
data class Frac(val num: Row, val den: Row) : Node {
    override val rows get() = listOf(num, den)
}
data class Sqrt(val body: Row, val index: Row? = null) : Node {
    override val rows get() = listOfNotNull(index, body)
}
// Se pega al nodo anterior al dibujar, como en LaTeX: «x^{2}» es Sym(x), Script.
data class Script(val sup: Row?, val sub: Row?) : Node {
    override val rows get() = listOfNotNull(sup, sub)
}
data class Cases(val lines: MutableList<Row>) : Node {
    override val rows get() = lines
}
data class Fence(val open: String, val close: String, val body: Row) : Node {
    override val rows get() = listOf(body)
}
// {…} suelto. Agrupa: en «{a+b}^{2}» el exponente es de todo el grupo.
data class Group(val body: Row) : Node {
    override val rows get() = listOf(body)
}

enum class Kind { Ord, Var, Bin, Rel, Fn, Open, Close, Punct, Space }

data class Glyph(val text: String, val kind: Kind)

private val GREEK = listOf(
    "alpha" to "α", "beta" to "β", "gamma" to "γ", "delta" to "δ", "epsilon" to "ϵ",
    "varepsilon" to "ε", "zeta" to "ζ", "eta" to "η", "theta" to "θ", "vartheta" to "ϑ",
    "iota" to "ι", "kappa" to "κ", "lambda" to "λ", "mu" to "μ", "nu" to "ν", "xi" to "ξ",
    "pi" to "π", "rho" to "ρ", "sigma" to "σ", "tau" to "τ", "upsilon" to "υ", "phi" to "ϕ",
    "varphi" to "φ", "chi" to "χ", "psi" to "ψ", "omega" to "ω",
    "Gamma" to "Γ", "Delta" to "Δ", "Theta" to "Θ", "Lambda" to "Λ", "Xi" to "Ξ", "Pi" to "Π",
    "Sigma" to "Σ", "Upsilon" to "Υ", "Phi" to "Φ", "Psi" to "Ψ", "Omega" to "Ω"
)

private val FUNCTIONS = listOf(
    "sin", "cos", "tan", "cot", "sec", "csc", "arcsin", "arccos", "arctan",
    "sinh", "cosh", "tanh", "log", "ln", "exp", "lim", "max", "min", "det", "gcd"
)

// Ancho de los espacios en em. Antes que SYMBOLS: Kotlin inicializa en orden.
val SPACE_EM = mapOf("\\;" to 0.28f, "\\," to 0.17f, "\\:" to 0.22f, "\\ " to 0.25f, "\\quad" to 1f, "\\qquad" to 2f)

// Comandos sin argumentos que el motor sabe dibujar.
val SYMBOLS: Map<String, Glyph> = buildMap {
    GREEK.forEach { (n, g) -> put("\\$n", Glyph(g, if (n[0].isUpperCase()) Kind.Ord else Kind.Var)) }
    FUNCTIONS.forEach { put("\\$it", Glyph(it, Kind.Fn)) }
    listOf("cdot" to "·", "div" to "÷", "times" to "×", "pm" to "±", "mp" to "∓", "circ" to "∘")
        .forEach { (n, g) -> put("\\$n", Glyph(g, Kind.Bin)) }
    listOf(
        "neq" to "≠", "ne" to "≠", "leq" to "≤", "le" to "≤", "geq" to "≥", "ge" to "≥",
        "lt" to "<", "gt" to ">", "approx" to "≈", "equiv" to "≡", "to" to "→",
        "rightarrow" to "→", "Rightarrow" to "⇒", "Leftrightarrow" to "⇔", "in" to "∈"
    ).forEach { (n, g) -> put("\\$n", Glyph(g, Kind.Rel)) }
    listOf(
        "infty" to "∞", "ldots" to "…", "cdots" to "⋯", "degree" to "°", "%" to "%",
        "differentialD" to "d", "exponentialE" to "e", "imaginaryI" to "i", "{" to "{", "}" to "}",
        "lbrace" to "{", "rbrace" to "}", "vert" to "|", "lbrack" to "[", "rbrack" to "]"
    ).forEach { (n, g) -> put("\\$n", Glyph(g, Kind.Ord)) }
    SPACE_EM.keys.forEach { put(it, Glyph(" ", Kind.Space)) }
}

fun glyphOf(text: String): Glyph = SYMBOLS[text] ?: when {
    text.length == 1 && text[0] in "+-*" -> Glyph(if (text == "-") "−" else text, Kind.Bin)
    text.length == 1 && text[0] in "=<>" -> Glyph(text, Kind.Rel)
    text.length == 1 && text[0] in "([" -> Glyph(text, Kind.Open)
    text.length == 1 && text[0] in ")]" -> Glyph(text, Kind.Close)
    text.length == 1 && text[0] in ",;" -> Glyph(text, Kind.Punct)
    text.codePointCount(0, text.length) == 1 && Character.isLetter(text.codePointAt(0)) -> Glyph(text, Kind.Var)
    else -> Glyph(text, Kind.Ord)
}

// --- Lectura ---

private class Tok(val text: String, val start: Int, val end: Int)

private fun tokenize(s: String): List<Tok> {
    val out = mutableListOf<Tok>()
    var i = 0
    while (i < s.length) {
        val c = s[i]
        val end = when {
            c == '\\' && i + 1 < s.length && s[i + 1].isLetter() -> {
                var j = i + 1
                while (j < s.length && s[j].isLetter()) j++
                j
            }
            c == '\\' && i + 1 < s.length -> i + 2
            s.startsWith("#?", i) -> i + 2
            else -> i + Character.charCount(s.codePointAt(i))
        }
        if (!c.isWhitespace()) out += Tok(s.substring(i, end), i, end)
        i = end
    }
    return out
}

private val TEXT_COMMANDS = setOf(
    "\\operatorname", "\\mathrm", "\\text", "\\textrm", "\\mathit", "\\mathbf", "\\mathbb", "\\mbox", "\\textit"
)

private class Parser(val src: String) {
    val t = tokenize(src)
    var i = 0

    fun peek() = t.getOrNull(i)?.text

    fun expect(text: String) {
        check(peek() == text) { "se esperaba $text" }
        i++
    }

    fun row(stop: (String) -> Boolean): Row {
        val r = Row()
        while (true) {
            val tok = peek() ?: break
            if (stop(tok)) break
            i++
            when (tok) {
                "^", "_" -> {
                    val arg = arg()
                    val last = r.items.lastOrNull()
                    r.items += when {
                        last is Script && tok == "^" && last.sup == null -> Script(arg, last.sub).also { r.items.removeAt(r.items.lastIndex) }
                        last is Script && tok == "_" && last.sub == null -> Script(last.sup, arg).also { r.items.removeAt(r.items.lastIndex) }
                        tok == "^" -> Script(arg, null)
                        else -> Script(null, arg)
                    }
                }
                "{" -> r.items += Group(row { it == "}" }.also { expect("}") })
                else -> node(tok)?.let { r.items += it }
            }
        }
        return r
    }

    // Argumento de \frac, ^, \sqrt: un grupo {…} o un solo token, como en LaTeX.
    fun arg(): Row {
        val tok = peek() ?: error("falta un argumento")
        if (tok == "{") {
            i++
            return row { it == "}" }.also { expect("}") }
        }
        i++
        return Row(listOfNotNull(node(tok)).toMutableList())
    }

    // Texto literal de un grupo {…} equilibrado, con sus espacios.
    fun rawGroup(): Int {
        expect("{")
        var depth = 1
        while (depth > 0) {
            val tok = peek() ?: error("grupo sin cerrar")
            if (tok == "{") depth++
            if (tok == "}") depth--
            i++
        }
        return t[i - 1].end
    }

    fun node(tok: String): Node? {
        val start = t[i - 1].start
        return when (tok) {
            "#?" -> null
            "}" -> error("} sin abrir")
            "\\placeholder" -> {
                if (peek() == "[") row { it == "]" }.also { expect("]") }
                if (peek() == "{") rawGroup()
                null
            }
            "\\frac", "\\dfrac", "\\tfrac" -> Frac(arg(), arg())
            "\\sqrt" -> {
                val index = if (peek() == "[") { i++; row { it == "]" }.also { expect("]") } } else null
                Sqrt(arg(), index)
            }
            "\\left", "\\mleft" -> {
                val open = peek() ?: error("falta delimitador"); i++
                val body = row { it == "\\right" || it == "\\mright" }
                i++
                val close = peek() ?: error("falta delimitador"); i++
                Fence(open, close, body)
            }
            "\\begin" -> {
                check(src.substring(t[i].start, rawGroup()) == "{cases}") { "entorno no soportado" }
                val lines = mutableListOf<Row>()
                while (true) {
                    lines += row { it == "\\\\" || it == "\\end" }
                    if (peek() == "\\\\") i++ else break
                }
                expect("\\end")
                check(src.substring(t[i].start, rawGroup()) == "{cases}") { "entorno sin cerrar" }
                Cases(lines)
            }
            in TEXT_COMMANDS -> Raw(src.substring(start, rawGroup()))
            else -> when {
                tok in SYMBOLS || !tok.startsWith("\\") || tok.length == 2 && !tok[1].isLetter() && tok != "\\\\" -> Sym(tok)
                else -> {
                    // Comando desconocido: él y sus grupos {…} pegados, tal cual.
                    var end = t[i - 1].end
                    while (peek() == "{") end = rawGroup()
                    Raw(src.substring(start, end))
                }
            }
        }
    }
}

// Nunca falla: lo que no se entiende queda como un único Raw con el texto original.
fun parseLatex(s: String): Row = try {
    val p = Parser(s)
    p.row { false }.also { check(p.i == p.t.size) }
} catch (e: RuntimeException) {
    Row(mutableListOf(Raw(s)))
}

// --- Escritura ---

fun writeLatex(r: Row): String = StringBuilder().apply { writeRow(r) }.toString()

private val TRAILING_COMMAND = Regex("\\\\[a-zA-Z]+$")

// «\pi x», no «\pix»: tras un comando con nombre, una letra necesita un espacio.
private fun StringBuilder.tok(s: String) {
    if (s.isNotEmpty() && s[0].isLetter() && TRAILING_COMMAND.containsMatchIn(this)) append(' ')
    append(s)
}

private fun StringBuilder.group(r: Row) {
    append('{'); writeRow(r); append('}')
}

private fun StringBuilder.writeRow(r: Row): Unit = r.items.forEach { n ->
    when (n) {
        is Sym -> tok(n.text)
        is Raw -> tok(n.latex)
        is Frac -> { append("\\frac"); group(n.num); group(n.den) }
        is Sqrt -> {
            append("\\sqrt")
            n.index?.let { append('['); writeRow(it); append(']') }
            group(n.body)
        }
        is Script -> {
            n.sub?.let { append('_'); group(it) }
            n.sup?.let { append('^'); group(it) }
        }
        is Cases -> {
            append("\\begin{cases}")
            n.lines.forEachIndexed { k, line -> if (k > 0) append("\\\\"); writeRow(line) }
            append("\\end{cases}")
        }
        is Fence -> { append("\\left"); tok(n.open); writeRow(n.body); append("\\right"); tok(n.close) }
        is Group -> group(n.body)
    }
}
