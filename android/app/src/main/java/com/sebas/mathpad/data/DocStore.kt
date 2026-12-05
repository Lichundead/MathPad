package com.sebas.mathpad.data

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONTokener
import java.io.File
import java.io.FileOutputStream

class DocStore(context: Context) {
    private val file = File(context.filesDir, "docs.json")

    val exists get() = file.exists()

    fun load(): AppState? = if (exists) parseState(file.readText()) else null

    // Se escribe aparte, se fuerza al disco y se renombra: ni un cierre a mitad de
    // escritura ni un apagón dejan docs.json cortado o vacío.
    @Synchronized
    fun save(state: AppState) {
        val tmp = File(file.path + ".tmp")
        FileOutputStream(tmp).use { it.write(state.toJson().toByteArray()); it.fd.sync() }
        if (!tmp.renameTo(file)) error("no se pudo guardar ${file.path}")
    }
}

// La v0.0.x (Capacitor) guardaba en el localStorage de su WebView, origen
// https://localhost. Un WebView invisible con ese origen lo lee una sola vez, al
// primer arranque de la versión nativa. done(ok, json): json es null si no había nada;
// ok = false si no se pudo leer (sin WebView, o no respondió en 10 s): hay que reintentar.
// shortcut: deja WebView en la app; quitarlo en la V1.1, cuando todos hayan migrado.
@SuppressLint("SetJavaScriptEnabled")
fun readLegacyStorage(context: Context, done: (ok: Boolean, json: String?) -> Unit) {
    var finished = false
    val once = { ok: Boolean, json: String? -> if (!finished) { finished = true; done(ok, json) } }
    val web = try { WebView(context) } catch (e: Exception) { return once(false, null) }
    android.os.Handler(context.mainLooper).postDelayed({ if (!finished) { web.destroy(); once(false, null) } }, 10_000)
    web.settings.javaScriptEnabled = true
    web.settings.domStorageEnabled = true
    web.webViewClient = object : WebViewClient() {
        override fun onPageFinished(view: WebView, url: String?) {
            view.evaluateJavascript("localStorage.getItem('mathpad:docs:v2')") { result ->
                view.destroy()
                // El resultado llega codificado como JSON: una cadena entre comillas o null.
                once(true, runCatching { JSONTokener(result).nextValue() as? String }.getOrNull())
            }
        }
    }
    web.loadDataWithBaseURL("https://localhost/", "<html></html>", "text/html", "utf-8", null)
}
