package com.sebas.mathpad.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.sebas.mathpad.data.Doc
import com.sebas.mathpad.export.buildMarkdown
import com.sebas.mathpad.export.copyToClipboard
import com.sebas.mathpad.export.docsToExport
import com.sebas.mathpad.export.exportName
import com.sebas.mathpad.export.promptText
import com.sebas.mathpad.export.renderPdf
import com.sebas.mathpad.export.renderPng
import com.sebas.mathpad.export.saveToDocuments
import com.sebas.mathpad.export.share
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Una exportación: qué archivo sale y de qué procedimientos.
private class Job(val ext: String, val mime: String, val docs: List<Doc>, val make: () -> ByteArray)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
// scope: el de la pantalla, no el de la hoja. Cerrar la hoja a mitad de una exportación
// no la cancela, y el aviso «Guardado en…» sigue llegando.
fun DeliverSheet(model: EditorModel, scope: CoroutineScope, onClose: () -> Unit, message: (String) -> Unit) {
    val context = LocalContext.current
    val fonts = rememberMathFonts()
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var busy by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf(false) }
    val app = model.app
    val code = app.studentCode
    val today = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }   // java.time no existe en Android 7

    // Android 7–9 pide permiso para escribir en Documents; al concederlo se repite la acción.
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) pending?.invoke() else message("Sin permiso de almacenamiento. Actívalo en Ajustes › Apps › MathPad.")
        pending = null
    }

    fun run(job: Job, save: Boolean) {
        if (job.docs.isEmpty()) { message("No hay nada escrito para exportar"); return }
        if (save && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            pending = { run(job, save) }
            permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            return
        }
        busy = true
        scope.launch {
            val name = exportName(code, job.docs, job.ext, today)
            val result = runCatching {
                val bytes = withContext(Dispatchers.Default) { job.make() }
                if (save) withContext(Dispatchers.IO) { saveToDocuments(context, bytes, name, job.mime) }
                else { share(context, bytes, name, job.mime); null }
            }
            busy = false
            result.onSuccess { path -> path?.let { message("Guardado en $it") }; onClose() }
                .onFailure {
                    if (it is CancellationException) throw it      // se cerró la app: no es un error
                    message("No se pudo completar: ${it.message ?: it.javaClass.simpleName}")
                }
        }
    }

    val current = docsToExport(app.docs, listOf(app.docs.indexOf(app.activeDoc)))
    val all = docsToExport(app.docs, app.docs.indices.toList())
    val pdfOne = Job("pdf", "application/pdf", current) { renderPdf(current, code, fonts) }
    val png = Job("png", "image/png", current) { renderPng(current[0], fonts) }
    val md = Job("md", "text/markdown", all) { buildMarkdown(all, code, today).toByteArray() }

    ModalBottomSheet(onDismissRequest = onClose, sheetState = sheet) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp)) {
            Text("Entregar", style = MaterialTheme.typography.titleLarge)
            Gap(8)
            OutlinedTextField(
                value = code,
                onValueChange = { v -> model.app = model.app.copy(studentCode = v) },
                label = { Text("Código del estudiante") },
                supportingText = { if (code.isBlank()) Text("Va en el nombre del archivo y en cada página del PDF.") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                modifier = Modifier.fillMaxWidth()
            )
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))

            Section("Este procedimiento", "«${app.activeDoc.name}»")
            Option("PDF", "Para imprimir o enviar a la profesora", enabled = !busy, onSave = { run(pdfOne, true) }, onShare = { run(pdfOne, false) })
            Option("Imagen", "Para mandar por WhatsApp", enabled = !busy, onSave = { run(png, true) }, onShare = { run(png, false) })

            if (app.docs.size > 1) {
                Section("Varios procedimientos", "Un PDF con los que elijas, cada uno en su página")
                TextButton(onClick = { picking = true }, enabled = !busy) { Text("Elegir procedimientos…") }
            }

            Section("Para la IA", "El procedimiento en texto, con las fórmulas en LaTeX")
            Option("Markdown (todos)", "Un archivo con todos tus procedimientos", enabled = !busy, onSave = { run(md, true) }, onShare = { run(md, false) })
            OutlinedButton(
                onClick = {
                    if (!app.activeDoc.lines.any { it.hasText }) message("No hay nada escrito para copiar")
                    else { copyToClipboard(context, promptText(app.activeDoc.lines, code)); message("Procedimiento copiado para la IA"); onClose() }
                },
                enabled = !busy, modifier = Modifier.fillMaxWidth()
            ) { Text("Copiar este procedimiento") }
        }
    }

    if (picking) PickDocs(app.docs, onDismiss = { picking = false }) { picked, save ->
        picking = false
        val chosen = docsToExport(app.docs, picked)
        run(Job("pdf", "application/pdf", chosen) { renderPdf(chosen, code, fonts) }, save)
    }
}

@Composable
private fun Section(title: String, subtitle: String) {
    Gap(16)
    HorizontalDivider()
    Gap(12)
    Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
    Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Option(title: String, hint: String, enabled: Boolean, onSave: () -> Unit, onShare: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onSave, enabled = enabled) { Text("Guardar") }
            FilledTonalButton(onClick = onShare, enabled = enabled) { Text("Compartir") }
        }
    }
}

// Todas marcadas: exportar todo sigue siendo un toque, y se pueden quitar los borradores.
@Composable
private fun PickDocs(docs: List<Doc>, onDismiss: () -> Unit, onPick: (List<Int>, Boolean) -> Unit) {
    val picked = remember { mutableStateListOf<Int>().apply { addAll(docs.indices) } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Procedimientos para el PDF") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                docs.forEachIndexed { i, d ->
                    Row(Modifier.fillMaxWidth().clickable { if (i in picked) picked.remove(i) else picked.add(i) },
                        verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(i in picked, onCheckedChange = null)
                        Text(d.name, Modifier.padding(start = 8.dp))
                    }
                }
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = { onPick(picked.toList(), true) }, enabled = picked.isNotEmpty()) { Text("Guardar") }
                TextButton(onClick = { onPick(picked.toList(), false) }, enabled = picked.isNotEmpty()) { Text("Compartir") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

@Composable
private fun Gap(dp: Int) = androidx.compose.foundation.layout.Spacer(Modifier.padding(top = dp.dp))
