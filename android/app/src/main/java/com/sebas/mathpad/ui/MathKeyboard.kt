package com.sebas.mathpad.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sebas.mathpad.core.parseLatex

// Lo que puede hacer una tecla. Insert lleva una plantilla LaTeX con huecos #?.
sealed interface KeyAction {
    data class Insert(val latex: String) : KeyAction
    data object Left : KeyAction
    data object Right : KeyAction
    data object Backspace : KeyAction
    data object NewLine : KeyAction
    data object Shift : KeyAction       // lo resuelve el propio teclado, no sale de aquí
}

// label: lo que se ve. preview: si la tecla es una estructura, se dibuja con el motor
// (una fracción se ve como fracción). spoken: lo que lee TalkBack.
private class Key(
    val label: String,
    val action: KeyAction,
    val spoken: String = label,
    val preview: String? = null,
    val weight: Float = 1f,
    val accent: Boolean = false,
)

private fun ins(label: String, latex: String = label, spoken: String = label, preview: String? = null, accent: Boolean = false) =
    Key(label, KeyAction.Insert(latex), spoken, preview, accent = accent)

private const val HOLE = "\\placeholder{}"

private val NUMBERS = listOf(
    listOf(ins("7"), ins("8"), ins("9"), ins("÷", "\\div", "dividido", accent = true),
        ins("(", spoken = "abre paréntesis", accent = true), ins(")", spoken = "cierra paréntesis", accent = true)),
    listOf(ins("4"), ins("5"), ins("6"), ins("×", "\\cdot", "por", accent = true),
        ins("xⁿ", "^{#?}", "potencia", "x^{$HOLE}", accent = true), ins("xₙ", "_{#?}", "subíndice", "x_{$HOLE}", accent = true)),
    listOf(ins("1"), ins("2"), ins("3"), ins("−", "-", "menos", accent = true),
        ins("√", "\\sqrt{#?}", "raíz cuadrada", "\\sqrt{$HOLE}", accent = true),
        ins("ⁿ√", "\\sqrt[#?]{#?}", "raíz enésima", "\\sqrt[$HOLE]{$HOLE}", accent = true)),
    listOf(ins("0"), ins("."), ins("=", accent = true), ins("+", spoken = "más", accent = true),
        ins("a/b", "\\frac{#?}{#?}", "fracción", "\\frac{$HOLE}{$HOLE}", accent = true), ins("π", "\\pi", "pi")),
    listOf(ins("x"), ins("y"), ins("z"), ins("±", "\\pm", "más menos", accent = true),
        ins("|x|", "\\left|#?\\right|", "valor absoluto", "\\left|$HOLE\\right|", accent = true),
        ins("{", "\\begin{cases}#?\\\\#?\\end{cases}", "sistema de ecuaciones", "\\begin{cases}$HOLE\\\\$HOLE\\end{cases}", accent = true)),
)

private val RELATIONS = listOf(
    listOf(ins("<", spoken = "menor que"), ins(">", spoken = "mayor que"), ins("≤", "\\leq", "menor o igual"),
        ins("≥", "\\geq", "mayor o igual"), ins("≠", "\\neq", "distinto"), ins("≈", "\\approx", "aproximadamente")),
    listOf(ins("∞", "\\infty", "infinito"), ins(","), ins(";"), ins("%", "\\%", "por ciento"),
        ins("°", "^{\\circ}", "grados"), ins("→", "\\to", "tiende a")),
)

private val GREEK = listOf("α" to "alpha", "β" to "beta", "γ" to "gamma", "δ" to "delta", "ε" to "epsilon",
    "θ" to "theta", "λ" to "lambda", "μ" to "mu", "ρ" to "rho", "σ" to "sigma", "τ" to "tau", "φ" to "phi",
    "ω" to "omega", "Γ" to "Gamma", "Δ" to "Delta", "Θ" to "Theta", "Λ" to "Lambda", "Σ" to "Sigma",
    "Φ" to "Phi", "Ω" to "Omega", "Π" to "Pi", "ψ" to "psi", "χ" to "chi", "η" to "eta")
    .map { (g, n) -> ins(g, "\\$n", n) }.chunked(6)

private val NAV = listOf(
    Key("←", KeyAction.Left, "mover a la izquierda"),
    Key("→", KeyAction.Right, "mover a la derecha"),
    Key("espacio", KeyAction.Insert("\\;"), weight = 2f),
    Key("⌫", KeyAction.Backspace, "borrar", weight = 1.5f),
    Key("↵", KeyAction.NewLine, "línea nueva", weight = 1.5f, accent = true),
)

private val TABS = listOf("123", "abc", "αβγ", "< ≠")

@Composable
fun MathKeyboard(onKey: (KeyAction) -> Unit, modifier: Modifier = Modifier) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var shift by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current
    val press = { a: KeyAction ->
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (a == KeyAction.Shift) shift = !shift else onKey(a)
        if (shift && a is KeyAction.Insert) shift = false     // un solo uso, como en el móvil
    }

    Column(modifier.background(MaterialTheme.colorScheme.surfaceContainer)) {
        PrimaryTabRow(selectedTabIndex = tab, containerColor = MaterialTheme.colorScheme.surfaceContainer) {
            TABS.forEachIndexed { i, t ->
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(t) },
                    unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Column(Modifier.padding(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val rows = when (tab) {
                0 -> NUMBERS
                1 -> letters(shift)
                2 -> GREEK
                else -> RELATIONS
            }
            rows.forEach { keys -> KeyRow { keys.forEach { KeyButton(it, press) } } }
            if (tab == 1) KeyRow {
                KeyButton(Key(if (shift) "⇧ MAYÚS" else "⇧ mayús", KeyAction.Shift, "mayúsculas", weight = 2f, accent = shift), press)
                listOf("ñ", "á", "é", "í", "ó", "ú").forEach { KeyButton(ins(if (shift) it.uppercase() else it), press) }
            }
            KeyRow { NAV.forEach { KeyButton(it, press) } }
        }
    }
}

private fun letters(shift: Boolean) = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm").map { r ->
    r.map { c -> (if (shift) c.uppercaseChar() else c).toString().let { ins(it) } }
}

@Composable
private fun KeyRow(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth().height(46.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), content = content)

@Composable
private fun RowScope.KeyButton(key: Key, onPress: (KeyAction) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val bg = if (key.accent) colors.primaryContainer else colors.surface
    val fg = if (key.accent) colors.onPrimaryContainer else colors.onSurface
    Box(
        Modifier.weight(key.weight).fillMaxWidth().height(46.dp)
            .clip(RoundedCornerShape(8.dp)).background(bg)
            .clickable { onPress(key.action) }
            .semantics { contentDescription = key.spoken },
        contentAlignment = Alignment.Center
    ) {
        if (key.preview != null) {
            val root = remember(key.preview) { parseLatex(key.preview) }
            MathFormula(root, key.preview, size = if (key.preview.contains("cases") || key.preview.contains("frac")) 14.sp else 19.sp,
                hint = 0.55f)
        } else {
            Text(key.label, color = fg, fontSize = if (key.label.length > 2) 14.sp else 20.sp,
                fontStyle = if (key.label.length == 1 && key.label[0].isLetter() && key.label[0].code < 0x370) FontStyle.Italic else FontStyle.Normal)
        }
    }
}
