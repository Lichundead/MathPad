package com.sebas.mathpad.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.res.ResourcesCompat
import com.sebas.mathpad.R
import com.sebas.mathpad.core.Row
import com.sebas.mathpad.render.Colors
import com.sebas.mathpad.render.MathFonts
import com.sebas.mathpad.render.layoutFormula

@Composable
fun rememberMathFonts(): MathFonts {
    val context = LocalContext.current
    return remember {
        MathFonts(
            ResourcesCompat.getFont(context, R.font.katex_main)!!,
            ResourcesCompat.getFont(context, R.font.katex_math_italic)!!
        )
    }
}

// Una fórmula dibujada. `version` cambia con cada tecla: el árbol es mutable y
// remember no vería el cambio solo. caret: fila e índice del cursor, si se edita.
@Composable
fun MathFormula(
    root: Row,
    version: Any,
    modifier: Modifier = Modifier,
    size: TextUnit = 22.sp,
    caret: Pair<Row, Int>? = null,
    hint: Float = 0.35f,               // opacidad de los huecos vacíos; en las teclas, más visibles
) {
    val fonts = rememberMathFonts()
    val density = LocalDensity.current
    val ink = MaterialTheme.colorScheme.onSurface
    val caretColor = MaterialTheme.colorScheme.primary
    val colors = remember(ink, hint) { Colors(ink.toArgb(), ink.copy(alpha = hint).toArgb(), ink.copy(alpha = 0.5f).toArgb()) }
    val px = with(density) { size.toPx() }
    val f = remember(version, px, colors) { layoutFormula(root, fonts, px, colors) }
    val pad = with(density) { 2.sp.toPx() }

    Canvas(modifier.size(with(density) { (f.width + pad * 2).toDp() }, with(density) { (f.ascent + f.descent).toDp() })) {
        drawIntoCanvas { f.draw(it.nativeCanvas, pad, f.ascent) }
        caret?.let { (row, i) ->
            f.caret(row, i)?.let { (x, top, bottom) ->
                drawLine(caretColor, Offset(pad + x, top), Offset(pad + x, bottom), strokeWidth = 2.dp.toPx())
            }
        }
    }
}
