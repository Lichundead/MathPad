package com.sebas.mathpad.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.sebas.mathpad.core.MathEditor
import com.sebas.mathpad.data.AppState
import com.sebas.mathpad.data.Line
import com.sebas.mathpad.data.addLine
import com.sebas.mathpad.data.insertLine
import com.sebas.mathpad.data.moveLine
import com.sebas.mathpad.data.removeLine
import com.sebas.mathpad.data.setRaw
import com.sebas.mathpad.data.toggleType

// Estado de la pantalla. `app` es lo que se guarda; el resto es de la sesión.
class EditorModel(initial: AppState) {
    var app by mutableStateOf(initial)
    var activeId by mutableStateOf<Int?>(null)
        private set
    // Árbol de la fórmula activa. Mutable: `version` avisa a Compose de cada cambio.
    var math: MathEditor? = null
        private set
    var version by mutableIntStateOf(0)
        private set

    val lines get() = app.activeDoc.lines

    fun activate(id: Int?) {
        val line = lines.firstOrNull { it.id == id }
        activeId = line?.id
        math = if (line != null && !line.isText) MathEditor(line.rawText) else null
        version++
    }

    fun add(isText: Boolean) {
        val (s, id) = app.addLine(activeId, isText)
        app = s
        activate(id)
    }

    fun key(a: KeyAction) {
        val m = math ?: return
        val id = activeId ?: return
        when (a) {
            is KeyAction.Insert -> m.insert(a.latex)
            KeyAction.Left -> m.left()
            KeyAction.Right -> m.right()
            KeyAction.Backspace -> if (m.root.items.isEmpty()) {
                // Borrar en una línea vacía la quita y sube a la anterior, como en un editor de texto.
                val i = lines.indexOfFirst { it.id == id }
                app = app.removeLine(id)
                activate(lines.getOrNull(i - 1)?.id)
                return
            } else m.backspace()
            KeyAction.NewLine -> { add(false); return }
            KeyAction.Shift -> {}
        }
        // Mover el cursor no reescribe la línea: lo guardado solo cambia si se edita.
        if (a !is KeyAction.Left && a !is KeyAction.Right) app = app.setRaw(id, m.latex())
        version++
    }

    fun setText(id: Int, text: String) {
        app = app.setRaw(id, text)
    }

    // Devuelve lo necesario para deshacer.
    fun delete(id: Int): Pair<Line, Int>? {
        val i = lines.indexOfFirst { it.id == id }
        if (i < 0) return null
        val line = lines[i]
        if (activeId == id) activate(null)
        app = app.removeLine(id)
        return line to i
    }

    fun undoDelete(line: Line, at: Int) {
        app = app.insertLine(line, at)
    }

    fun move(from: Int, to: Int) {
        app = app.moveLine(from, to)
    }

    fun toggleType(id: Int) {
        app = app.toggleType(id)
        activate(id)
    }

    fun switchDoc(id: Double) {
        app = app.copy(activeDocId = id)
        activate(null)
    }

    fun replace(f: (AppState) -> AppState) {
        app = f(app)
        activate(null)
    }
}
