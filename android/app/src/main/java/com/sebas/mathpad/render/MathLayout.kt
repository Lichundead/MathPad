package com.sebas.mathpad.render

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import com.sebas.mathpad.core.Cases
import com.sebas.mathpad.core.Fence
import com.sebas.mathpad.core.Frac
import com.sebas.mathpad.core.Group
import com.sebas.mathpad.core.Kind
import com.sebas.mathpad.core.Node
import com.sebas.mathpad.core.Raw
import com.sebas.mathpad.core.Row
import com.sebas.mathpad.core.SPACE_EM
import com.sebas.mathpad.core.Script
import com.sebas.mathpad.core.Sqrt
import com.sebas.mathpad.core.Sym
import com.sebas.mathpad.core.glyphOf
import java.util.IdentityHashMap

// Composición tipográfica al estilo TeX, simplificada al subconjunto del teclado.
// Todo en px; y crece hacia abajo, como en Canvas. «asc» y «desc» se miden desde la
// línea base. Un solo motor para pantalla, PNG y PDF: se ven igual en los tres.

class MathFonts(val main: Typeface, val italic: Typeface)

class Colors(val ink: Int, val hint: Int, val raw: Int)

// Fórmula ya compuesta: se mide una vez y se dibuja las veces que haga falta.
class Formula internal constructor(private val box: Box, private val carets: IdentityHashMap<Row, Carets>) {
    val width get() = box.w
    val ascent get() = box.asc
    val descent get() = box.desc

    fun draw(canvas: Canvas, x: Float, baseline: Float) = box.draw(canvas, x, baseline)

    // Rectángulo del cursor (x, arriba, abajo) en coordenadas de draw(x = 0, baseline = ascent).
    fun caret(row: Row, index: Int): FloatArray? {
        val c = carets[row] ?: return null
        val x = c.xs[index.coerceIn(0, c.xs.lastIndex)]
        return floatArrayOf(x, ascent + c.baseline - c.asc, ascent + c.baseline + c.desc)
    }
}

internal class Carets(val xs: FloatArray, val baseline: Float, val asc: Float, val desc: Float)

internal class Box(val w: Float, val asc: Float, val desc: Float) {
    val ops = mutableListOf<(Canvas, Float, Float) -> Unit>()
    val children = mutableListOf<Triple<Box, Float, Float>>()     // hijo, dx, dy de su línea base
    var caretsOf: Row? = null
    var caretXs: FloatArray? = null

    fun add(child: Box, dx: Float, dy: Float) = children.add(Triple(child, dx, dy))

    fun draw(c: Canvas, x: Float, y: Float) {
        ops.forEach { it(c, x, y) }
        children.forEach { (b, dx, dy) -> b.draw(c, x + dx, y + dy) }
    }

    fun collectCarets(x: Float, y: Float, out: IdentityHashMap<Row, Carets>) {
        caretsOf?.let { out[it] = Carets(caretXs!!.map { cx -> cx + x }.toFloatArray(), y, asc, desc) }
        children.forEach { (b, dx, dy) -> b.collectCarets(x + dx, y + dy, out) }
    }
}

fun layoutFormula(root: Row, fonts: MathFonts, sizePx: Float, colors: Colors): Formula {
    val box = Typesetter(fonts, colors, sizePx).row(root, sizePx, top = true)
    val carets = IdentityHashMap<Row, Carets>()
    box.collectCarets(0f, 0f, carets)
    return Formula(box, carets)
}

private class Typesetter(val fonts: MathFonts, val colors: Colors, val base: Float) {
    // Dentro de un exponente o subíndice: sin los espacios de operador, como TeX.
    fun small(em: Float) = em < base * 0.95f

    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
    val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
    }

    fun text(s: String, face: Typeface, em: Float, color: Int): Box {
        paint.typeface = face
        paint.textSize = em
        val w = paint.measureText(s)
        return Box(w, 0.75f * em, 0.25f * em).apply {
            ops += { c, x, y ->
                paint.typeface = face; paint.textSize = em; paint.color = color
                c.drawText(s, x, y, paint)
            }
        }
    }

    fun line(b: Box, x1: Float, y1: Float, x2: Float, y2: Float, width: Float, color: Int = colors.ink) {
        b.ops += { c, x, y -> stroke.strokeWidth = width; stroke.color = color; c.drawLine(x + x1, y + y1, x + x2, y + y2, stroke) }
    }

    fun path(b: Box, width: Float, build: Path.() -> Unit) {
        val p = Path().apply(build)
        b.ops += { c, x, y ->
            stroke.strokeWidth = width; stroke.color = colors.ink
            c.save(); c.translate(x, y); c.drawPath(p, stroke); c.restore()
        }
    }

    // Una fila: los átomos en línea, con el espacio de TeX según su clase.
    fun row(r: Row, em: Float, top: Boolean = false): Box {
        if (r.items.isEmpty() && !top) return placeholder(r, em)
        val placed = mutableListOf<Pair<Box, Float>>()
        val xs = mutableListOf<Float>()
        var x = 0f
        var prevKind: Kind? = null
        r.items.forEach { n ->
            xs += x
            if (n is Script) {
                // Pegado a la caja anterior, sin espacio; la clase sigue siendo la de la base.
                val b = script(n, placed.lastOrNull()?.first, em)
                placed += b to x
                x += b.w
                return@forEach
            }
            val kind = kindOf(n, prevKind)
            if (!small(em)) x += spaceBefore(prevKind, kind) * em
            val b = node(n, em)
            placed += b to x
            x += b.w + if (small(em)) 0f else spaceAfter(kind) * em
            prevKind = kind
        }
        xs += x
        return Box(x, maxOf(placed.maxOfOrNull { it.first.asc } ?: 0f, 0.75f * em),
            maxOf(placed.maxOfOrNull { it.first.desc } ?: 0f, 0.25f * em)).apply {
            placed.forEach { (b, bx) -> add(b, bx, 0f) }
            caretsOf = r
            caretXs = xs.toFloatArray()
        }
    }

    // Hueco vacío: un cuadrito tenue, como en MathLive.
    fun placeholder(r: Row, em: Float): Box {
        val w = 0.62f * em
        return Box(w, 0.62f * em, 0.08f * em).apply {
            ops += { c, x, y ->
                stroke.strokeWidth = 0.05f * em; stroke.color = colors.hint
                c.drawRect(x + 0.08f * em, y - 0.58f * em, x + w - 0.08f * em, y + 0.04f * em, stroke)
            }
            caretsOf = r
            caretXs = floatArrayOf(w / 2)
        }
    }

    fun kindOf(n: Node, prev: Kind?): Kind = when (n) {
        is Sym -> glyphOf(n.text).kind.let {
            // Signo unario: «-3», «=-2». Sin espacios de operador.
            if (it == Kind.Bin && (prev == null || prev in UNARY_AFTER)) Kind.Ord else it
        }
        is Fence -> Kind.Ord
        is Raw -> if (n.latex.startsWith("\\operatorname")) Kind.Fn else Kind.Ord   // «sen x», no «senx»
        else -> Kind.Ord
    }

    fun node(n: Node, em: Float): Box = when (n) {
        is Sym -> sym(n.text, em)
        is Raw -> raw(n.latex, em)
        is Frac -> frac(n, em)
        is Sqrt -> sqrt(n, em)
        is Cases -> cases(n, em)
        is Fence -> fence(n, em)
        is Script -> script(n, null, em)
        is Group -> row(n.body, em, top = n.body.items.isEmpty())   // «{}» vacío no dibuja hueco
    }

    fun sym(s: String, em: Float): Box {
        if (s == "&") return Box(em, 0f, 0f)
        SPACE_EM[s]?.let { return Box(it * em, 0f, 0f) }
        val g = glyphOf(s)
        return text(g.text, if (g.kind == Kind.Var) fonts.italic else fonts.main, em, colors.ink)
    }

    // \text{…}, \operatorname{…}: su contenido en redonda. Lo demás, el código en gris:
    // se ve que está ahí y nada se pierde.
    fun raw(latex: String, em: Float): Box {
        val m = TEXT_LIKE.matchEntire(latex)
        return if (m != null) text(m.groupValues[1], fonts.main, em, colors.ink)
        else text(latex, fonts.main, em * 0.8f, colors.raw)
    }

    fun frac(f: Frac, em: Float): Box {
        val inner = if (small(em)) em * 0.85f else em
        val n = row(f.num, inner)
        val d = row(f.den, inner)
        val pad = 0.12f * em
        val w = maxOf(n.w, d.w) + 2 * pad
        val rule = 0.05f * em
        val axis = AXIS * em
        val gap = 0.14f * em
        val nb = -axis - rule / 2 - gap - n.desc
        val db = -axis + rule / 2 + gap + d.asc
        return Box(w, -(nb - n.asc), db + d.desc).apply {
            add(n, (w - n.w) / 2, nb)
            add(d, (w - d.w) / 2, db)
            line(this, pad / 2, -axis, w - pad / 2, -axis, rule)
        }
    }

    fun sqrt(s: Sqrt, em: Float): Box {
        val body = row(s.body, em)
        val index = s.index?.let { row(it, em * 0.6f) }
        val rule = 0.05f * em
        val gap = 0.12f * em
        val top = -(body.asc + gap)
        val bottom = body.desc + 0.05f * em
        val mid = top + (bottom - top) * 0.62f
        val shift = index?.let { maxOf(0f, it.w - 0.28f * em) } ?: 0f
        val signW = 0.62f * em
        val w = shift + signW + body.w + 0.12f * em
        val asc = maxOf(-top + rule, index?.let { -(mid - 0.08f * em) + it.asc + it.desc } ?: 0f)
        return Box(w, asc, bottom + rule).apply {
            path(this, rule * 1.1f) {
                moveTo(shift + 0.06f * em, mid + 0.04f * em)
                lineTo(shift + 0.18f * em, mid - 0.04f * em)
                lineTo(shift + 0.34f * em, bottom)
                lineTo(shift + 0.56f * em, top)
                lineTo(w, top)
            }
            add(body, shift + signW, 0f)
            index?.let { add(it, shift + 0.28f * em - it.w, mid - 0.08f * em - it.desc) }
        }
    }

    // Se pega a la caja anterior: sube por encima de su altura, no de la del renglón.
    fun script(s: Script, nucleus: Box?, em: Float): Box {
        val small = maxOf(em * 0.7f, base * 0.5f)
        val baseAsc = nucleus?.asc ?: 0.75f * em
        val baseDesc = nucleus?.desc ?: 0.25f * em
        val sup = s.sup?.let { row(it, small) }
        val sub = s.sub?.let { row(it, small) }
        var up = sup?.let { maxOf(0.42f * em, baseAsc - 0.3f * em, it.desc + 0.25f * em) } ?: 0f
        var down = sub?.let { maxOf(0.2f * em, baseDesc - 0.05f * em, it.asc - 0.45f * em) } ?: 0f
        if (sup != null && sub != null) {
            val clash = 0.2f * em - ((up - sup.desc) - (sub.asc - down))
            if (clash > 0) { up += clash / 2; down += clash / 2 }
        }
        val w = maxOf(sup?.w ?: 0f, sub?.w ?: 0f) + 0.05f * em
        val asc = maxOf(sup?.let { up + it.asc } ?: 0f, 0f)
        val desc = maxOf(sub?.let { down + it.desc } ?: 0f, 0f)
        return Box(w, asc, desc).apply {
            sup?.let { add(it, 0.03f * em, -up) }
            sub?.let { add(it, 0.03f * em, down) }
        }
    }

    fun cases(k: Cases, em: Float): Box {
        val rows = k.lines.map { row(it, em) }
        val lead = 0.22f * em
        val heights = rows.map { it.asc + it.desc }
        val total = heights.sum() + lead * (rows.size - 1)
        val braceW = 0.5f * em
        val top = -AXIS * em - total / 2
        val w = braceW + 0.15f * em + (rows.maxOfOrNull { it.w } ?: 0f)
        return Box(w, -top, total + top).apply {
            brace(this, 0.1f * em, top, top + total, braceW - 0.2f * em, em, left = true)
            var y = top
            rows.forEachIndexed { i, b ->
                add(b, braceW + 0.15f * em, y + b.asc)
                y += heights[i] + lead
            }
        }
    }

    fun fence(f: Fence, em: Float): Box {
        val body = row(f.body, em)
        val asc = maxOf(body.asc, 0.75f * em) + 0.08f * em
        val desc = maxOf(body.desc, 0.25f * em) + 0.08f * em
        val dw = 0.42f * em
        val lw = if (f.open == ".") 0f else dw
        val rw = if (f.close == ".") 0f else dw
        return Box(lw + body.w + rw, asc, desc).apply {
            delim(this, f.open, 0f, -asc, desc, lw, em, left = true)
            add(body, lw, 0f)
            delim(this, f.close, lw + body.w, -asc, desc, rw, em, left = false)
        }
    }

    // Delimitadores dibujados: crecen con lo que encierran, sin fuentes de tamaño.
    fun delim(b: Box, d: String, x: Float, top: Float, bottom: Float, w: Float, em: Float, left: Boolean) {
        val t = 0.055f * em
        val inX = if (left) x + w * 0.75f else x + w * 0.25f
        val outX = if (left) x + w * 0.3f else x + w * 0.7f
        when (d) {
            "(", ")" -> path(b, t) {
                moveTo(inX, top); quadTo(outX - (inX - outX) * 0.3f, (top + bottom) / 2, inX, bottom)
            }
            "[", "]", "\\lbrack", "\\rbrack" -> path(b, t) {
                moveTo(inX, top); lineTo(outX, top); lineTo(outX, bottom); lineTo(inX, bottom)
            }
            "|", "\\vert", "\\lvert", "\\rvert" -> line(b, (x + w / 2), top, (x + w / 2), bottom, t)
            "\\{", "\\}", "\\lbrace", "\\rbrace" -> brace(b, x + w * 0.15f, top, bottom, w * 0.7f, em, left)
            else -> {}
        }
    }

    fun brace(b: Box, x: Float, top: Float, bottom: Float, w: Float, em: Float, left: Boolean) = path(b, 0.055f * em) {
        val mid = (top + bottom) / 2
        val (o, i) = if (left) x + w to x else x to x + w      // o: lado de los extremos, i: el pico
        val c = if (left) x + w / 2 else x + w / 2
        moveTo(o, top)
        quadTo(c, top, c, top + w)
        lineTo(c, mid - w / 2)
        quadTo(c, mid, i, mid)
        quadTo(c, mid, c, mid + w / 2)
        lineTo(c, bottom - w)
        quadTo(c, bottom, o, bottom)
    }

    companion object {
        const val AXIS = 0.25f
        val UNARY_AFTER = setOf(Kind.Bin, Kind.Rel, Kind.Open, Kind.Punct)
        val TEXT_LIKE = Regex("\\\\(?:text|textrm|mathrm|operatorname|mbox|mathit|textit|mathbf)\\{(.*)\\}", RegexOption.DOT_MATCHES_ALL)

        fun spaceBefore(prev: Kind?, k: Kind) = when {
            prev == null -> 0f
            k == Kind.Bin -> 0.22f
            k == Kind.Rel && prev != Kind.Rel -> 0.28f
            prev == Kind.Fn && k != Kind.Open -> 0.17f
            else -> 0f
        }

        fun spaceAfter(k: Kind) = when (k) {
            Kind.Bin -> 0.22f
            Kind.Rel -> 0.28f
            Kind.Punct -> 0.17f
            else -> 0f
        }
    }
}
