package com.sebas.mathpad.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.sebas.mathpad.R
import com.sebas.mathpad.core.parseLatex
import com.sebas.mathpad.data.Line
import com.sebas.mathpad.data.addDoc
import com.sebas.mathpad.data.deleteDoc
import com.sebas.mathpad.data.renameDoc
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(model: EditorModel) {
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var docsOpen by remember { mutableStateOf(false) }
    var deliverOpen by remember { mutableStateOf(false) }

    BackHandler(enabled = model.activeId != null) { focus.clearFocus(); model.activate(null) }

    val activeLine = model.lines.firstOrNull { it.id == model.activeId }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(
                        Modifier.clip(RoundedCornerShape(8.dp)).clickable { docsOpen = true }.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(model.app.activeDoc.name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false))
                        Icon(painterResource(R.drawable.ic_arrow_drop_down), contentDescription = "Cambiar de procedimiento")
                    }
                },
                actions = {
                    FilledTonalButton(onClick = { focus.clearFocus(); model.activate(null); deliverOpen = true },
                        modifier = Modifier.padding(end = 8.dp)) {
                        Icon(painterResource(R.drawable.ic_send), contentDescription = null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Entregar")
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            Column(Modifier.navigationBarsPadding().imePadding()) {
                if (activeLine != null && !activeLine.isText) MathKeyboard(model::key)
                ActionBar(
                    editing = activeLine != null,
                    onDone = { focus.clearFocus(); model.activate(null) },
                    onAdd = { isText -> model.add(isText) }
                )
            }
        }
    ) { padding ->
        if (model.lines.isEmpty()) {
            EmptyHint(Modifier.padding(padding))
        } else {
            Lines(model, padding,
                onDelete = { id ->
                    val undo = model.delete(id) ?: return@Lines
                    scope.launch {
                        snackbar.currentSnackbarData?.dismiss()
                        if (snackbar.showSnackbar("Línea ${undo.at + 1} borrada", "Deshacer", withDismissAction = true,
                            duration = SnackbarDuration.Long)     // con acción, por defecto no se cierra nunca
                            == SnackbarResult.ActionPerformed) model.undoDelete(undo)
                    }
                })
        }
    }

    if (docsOpen) DocsSheet(model, onClose = { docsOpen = false })
    if (deliverOpen) DeliverSheet(model, scope, onClose = { deliverOpen = false }) { msg ->
        scope.launch { snackbar.currentSnackbarData?.dismiss(); snackbar.showSnackbar(msg, withDismissAction = true) }
    }
}

@Composable
private fun Lines(model: EditorModel, padding: PaddingValues, onDelete: (Int) -> Unit) {
    val list = rememberLazyListState()
    val haptic = LocalHapticFeedback.current
    var dragId by remember { mutableStateOf<Int?>(null) }
    var dragDy by remember { mutableFloatStateOf(0f) }
    // Tras mover, el índice que debe tener la fila arrastrada. Hasta que el layout lo
    // refleje, visibleItemsInfo es viejo y otro movimiento desharía el anterior.
    var expectIndex by remember { mutableStateOf<Int?>(null) }

    // La línea activa siempre a la vista: al crearla, al tocarla o al abrirse un teclado.
    LaunchedEffect(model.activeId, model.lines.size) {
        val i = model.lines.indexOfFirst { it.id == model.activeId }
        if (i >= 0 && list.layoutInfo.visibleItemsInfo.none { it.index == i && it.offset >= 0 }) list.animateScrollToItem(i)
    }

    LazyColumn(state = list, contentPadding = padding, modifier = Modifier.fillMaxSize()) {
        itemsIndexed(model.lines, key = { _, l -> l.id }) { index, line ->
            val dragging = dragId == line.id
            LineRow(
                line = line,
                number = index + 1,
                model = model,
                last = index == model.lines.lastIndex,
                onDelete = { onDelete(line.id) },
                modifier = Modifier
                    .then(if (dragging) Modifier.zIndex(1f) else Modifier.animateItem())
                    .graphicsLayer {
                        translationY = if (dragging) dragDy else 0f
                        shadowElevation = if (dragging) 8f else 0f
                    }
                    // Mantener pulsado y arrastrar reordena. Se mueve en vivo al cruzar a la vecina.
                    .pointerInput(line.id) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = { dragId = line.id; dragDy = 0f; expectIndex = null; haptic.performHapticFeedback(HapticFeedbackType.LongPress) },
                            onDragEnd = { dragId = null; dragDy = 0f; expectIndex = null },
                            onDragCancel = { dragId = null; dragDy = 0f; expectIndex = null },
                            onDrag = { change, amount ->
                                change.consume()
                                dragDy += amount.y
                                val items = list.layoutInfo.visibleItemsInfo
                                val cur = items.firstOrNull { it.key == line.id } ?: return@detectDragGesturesAfterLongPress
                                if (expectIndex != null && cur.index != expectIndex) return@detectDragGesturesAfterLongPress
                                expectIndex = null
                                val center = cur.offset + dragDy + cur.size / 2
                                // Solo líneas: el espacio final de la lista no es un destino.
                                val target = items.firstOrNull {
                                    it.key != line.id && it.index in model.lines.indices && center >= it.offset && center <= it.offset + it.size
                                }
                                if (target != null) {
                                    model.move(cur.index, target.index)
                                    dragDy += cur.offset - target.offset
                                    expectIndex = target.index
                                }
                            }
                        )
                    }
            )
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun LineRow(line: Line, number: Int, model: EditorModel, last: Boolean, onDelete: () -> Unit, modifier: Modifier) {
    val active = model.activeId == line.id
    val colors = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (active) colors.primaryContainer.copy(alpha = 0.45f) else Color.Transparent)
            .border(1.dp, if (active) colors.primary else Color.Transparent, RoundedCornerShape(8.dp))
            .clickable(enabled = !active) {
                if (!line.isText) focus.clearFocus()        // cierra el teclado del sistema
                model.activate(line.id)
            }
            .padding(start = 4.dp, top = 6.dp, bottom = 6.dp)
            .semantics {
                contentDescription = "Línea $number, " + (if (line.isText) "texto: " else "fórmula: ") + line.rawText
            },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("$number.", color = colors.onSurfaceVariant, textAlign = TextAlign.End, modifier = Modifier.width(28.dp))
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
            when {
                line.isText && active -> TextLine(line, model)
                line.isText -> Text(line.rawText.ifBlank { "Texto vacío" },
                    color = if (line.hasText) colors.onSurface else colors.outline,
                    style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(vertical = 12.dp))
                active -> model.math?.let { m -> MathFormula(m.root, model.version, caret = m.row to m.index) }
                line.hasText -> {
                    val root = remember(line.rawText) { parseLatex(line.rawText) }
                    MathFormula(root, line.rawText)
                }
                else -> Text("Fórmula vacía", color = colors.outline)
            }
        }
        if (active) LineMenu(line, number, last, model, onDelete) else Spacer(Modifier.width(12.dp))
    }
}

@Composable
private fun TextLine(line: Line, model: EditorModel) {
    val req = remember { FocusRequester() }
    val focus = LocalFocusManager.current
    val colors = MaterialTheme.colorScheme
    LaunchedEffect(line.id) { req.requestFocus() }
    // BasicTextField y no TextField: sin relleno propio, el texto no salta al activarse.
    BasicTextField(
        value = line.rawText,
        onValueChange = { model.setText(line.id, it) },
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
        cursorBrush = SolidColor(colors.primary),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focus.clearFocus(); model.activate(null) }),
        modifier = Modifier.focusRequester(req).widthIn(min = 280.dp).padding(vertical = 12.dp),
        decorationBox = { field ->
            if (line.rawText.isEmpty()) Text(
                if (model.lines.firstOrNull()?.id == line.id) "Escribe el enunciado del problema…" else "Explica tu paso (ej. «Despejo x»)…",
                style = MaterialTheme.typography.bodyLarge, color = colors.outline)
            field()
        }
    )
}

@Composable
private fun LineMenu(line: Line, number: Int, last: Boolean, model: EditorModel, onDelete: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(painterResource(R.drawable.ic_more_vert), contentDescription = "Opciones de la línea $number")
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            val i = number - 1
            DropdownMenuItem(text = { Text("Subir") }, enabled = i > 0, onClick = { open = false; model.move(i, i - 1) })
            DropdownMenuItem(text = { Text("Bajar") }, enabled = !last, onClick = { open = false; model.move(i, i + 1) })
            DropdownMenuItem(text = { Text(if (line.isText) "Convertir en fórmula" else "Convertir en texto") },
                onClick = { open = false; model.toggleType(line.id) })
            HorizontalDivider()
            DropdownMenuItem(text = { Text("Borrar línea", color = MaterialTheme.colorScheme.error) },
                onClick = { open = false; onDelete() })
        }
    }
}

@Composable
private fun ActionBar(editing: Boolean, onDone: () -> Unit, onAdd: (Boolean) -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (editing) {
                OutlinedButton(onClick = onDone, contentPadding = PaddingValues(horizontal = 12.dp)) {
                    Icon(painterResource(R.drawable.ic_check), contentDescription = null, Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Listo")
                }
            }
            Button(onClick = { onAdd(false) }, modifier = Modifier.weight(1f)) {
                Icon(painterResource(R.drawable.ic_add), contentDescription = null, Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Fórmula")
            }
            FilledTonalButton(onClick = { onAdd(true) }, modifier = Modifier.weight(1f)) {
                Icon(painterResource(R.drawable.ic_add), contentDescription = null, Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Texto")
            }
        }
    }
}

@Composable
private fun EmptyHint(modifier: Modifier) {
    Column(modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Este procedimiento está vacío", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        Text("Toca «Fórmula» para escribir una ecuación o «Texto» para explicar un paso. " +
            "Cuando termines, toca «Entregar».",
            textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// --- Procedimientos: cambiar, crear, renombrar, borrar ---

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DocsSheet(model: EditorModel, onClose: () -> Unit) {
    var naming by remember { mutableStateOf<String?>(null) }    // "new" | "rename"
    var confirmDelete by remember { mutableStateOf(false) }
    val app = model.app

    ModalBottomSheet(onDismissRequest = onClose) {
        Column(Modifier.padding(bottom = 16.dp)) {
            Text("Procedimientos", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
            app.docs.forEach { d ->
                val on = d.id == app.activeDocId
                Row(
                    Modifier.fillMaxWidth().clickable { model.switchDoc(d.id); onClose() }
                        .background(if (on) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                        .padding(horizontal = 24.dp, vertical = 14.dp)
                ) {
                    Text(d.name, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${d.lines.count { it.hasText }} líneas", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            TextButton(onClick = { naming = "new" }, modifier = Modifier.padding(horizontal = 12.dp)) { Text("Nuevo procedimiento") }
            TextButton(onClick = { naming = "rename" }, modifier = Modifier.padding(horizontal = 12.dp)) { Text("Renombrar «${app.activeDoc.name}»") }
            TextButton(onClick = { confirmDelete = true }, modifier = Modifier.padding(horizontal = 12.dp)) {
                Text(if (app.docs.size > 1) "Borrar «${app.activeDoc.name}»" else "Vaciar «${app.activeDoc.name}»",
                    color = MaterialTheme.colorScheme.error)
            }
        }
    }

    naming?.let { mode ->
        NameDialog(
            title = if (mode == "new") "Nuevo procedimiento" else "Renombrar procedimiento",
            initial = if (mode == "new") "" else app.activeDoc.name,
            onDismiss = { naming = null },
            onOk = { name ->
                model.replace { if (mode == "new") it.addDoc(name) else it.renameDoc(name) }
                naming = null
                onClose()
            }
        )
    }

    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text(if (app.docs.size > 1) "¿Borrar «${app.activeDoc.name}»?" else "¿Vaciar «${app.activeDoc.name}»?") },
        text = { Text("Se borran todas sus líneas. No se puede deshacer.") },
        confirmButton = {
            TextButton(onClick = { model.replace { it.deleteDoc() }; confirmDelete = false; onClose() }) {
                Text("Borrar", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancelar") } }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onOk: (String) -> Unit, okLabel: String = "Guardar") {
    var text by remember { mutableStateOf(initial) }
    val req = remember { FocusRequester() }
    LaunchedEffect(Unit) { req.requestFocus() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(text, { text = it }, singleLine = true, modifier = Modifier.focusRequester(req),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (text.isNotBlank()) onOk(text.trim()) }))
        },
        confirmButton = { TextButton(onClick = { onOk(text.trim()) }, enabled = text.isNotBlank()) { Text(okLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

