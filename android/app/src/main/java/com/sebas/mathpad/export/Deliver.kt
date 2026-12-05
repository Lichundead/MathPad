package com.sebas.mathpad.export

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File

// Guardar: Documents/MathPad, la carpeta que ve cualquier gestor de archivos.
// Nunca sobrescribe. Devuelve la ruta tal como la verá el estudiante.
fun saveToDocuments(context: Context, bytes: ByteArray, name: String, mime: String): String {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val r = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOCUMENTS}/MathPad")
        }
        // Si el nombre ya existe, MediaStore añade « (1)» él solo: no hay que buscar hueco.
        val uri = r.insert(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
            ?: error("MediaStore no creó el archivo")
        try {
            r.openOutputStream(uri)!!.use { it.write(bytes) }
        } catch (e: Exception) {
            r.delete(uri, null, null)       // sin archivos vacíos a medio escribir
            throw e
        }
        val final = r.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: name
        return "Documents/MathPad/$final"
    }
    // Android 7–9: ruta directa, con el permiso que pide quien llama.
    @Suppress("DEPRECATION")
    val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), "MathPad")
    dir.mkdirs()
    val file = (1..99).map { File(dir, numberedName(name, it)) }.firstOrNull { !it.exists() }
        ?: error("demasiados archivos con el nombre $name")
    file.writeBytes(bytes)
    return "Documents/MathPad/${file.name}"
}

// Compartir: a WhatsApp, correo, Drive… La caché basta: es de paso.
fun share(context: Context, bytes: ByteArray, name: String, mime: String) {
    val dir = File(context.cacheDir, "export").apply { deleteRecursively(); mkdirs() }
    val file = File(dir, name).apply { writeBytes(bytes) }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val send = Intent(Intent.ACTION_SEND)
        .setType(mime)
        .putExtra(Intent.EXTRA_STREAM, uri)
        .putExtra(Intent.EXTRA_SUBJECT, name.substringBeforeLast('.'))
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        .apply { clipData = ClipData.newRawUri(name, uri) }     // también lo lee el menú de compartir, para la vista previa
    context.startActivity(Intent.createChooser(send, "Compartir").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

fun copyToClipboard(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("MathPad", text))
}
