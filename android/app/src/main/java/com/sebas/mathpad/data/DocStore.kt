package com.sebas.mathpad.data

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONTokener
import java.io.File

class DocStore(context: Context) {
    private val file = File(context.filesDir, "docs.json")

    val exists get() = file.exists()

    fun load(): AppState? = if (exists) parseState(file.readText()) else null

    // Se escribe aparte y se renombra: un cierre a mitad de escritura no deja un
    // archivo cortado, y con él todos los procedimientos perdidos.
    @Synchronized
    fun save(state: AppState) {
        val tmp = File(file.path + ".tmp")
        tmp.writeText(state.toJson())
        if (!tmp.renameTo(file)) error("no se pudo guardar ${file.path}")
    }
}

// La v0.0.x (Capacitor) guardaba en el localStorage de su WebView, origen
// https://localhost. Un WebView invisible con ese origen lo lee una sola vez, al
// primer arranque de la versión nativa; devuelve null si no había nada.
// shortcut: deja WebView en la app; quitarlo en la V1.1, cuando todos hayan migrado.
// Sin WebView en el móvil (o si no responde en 10 s) se arranca vacío: la v0.0.x
// tampoco habría podido funcionar ahí, así que no había nada que leer.
@SuppressLint("SetJavaScriptEnabled")
fun readLegacyStorage(context: Context, done: (String?) -> Unit) {
    var finished = false
    val once = { json: String? -> if (!finished) { finished = true; done(json) } }
    val web = try { WebView(context) } catch (e: Exception) { return once(null) }
    android.os.Handler(context.mainLooper).postDelayed({ if (!finished) { web.destroy(); once(null) } }, 10_000)
    web.settings.javaScriptEnabled = true
    web.settings.domStorageEnabled = true
    web.webViewClient = object : WebViewClient() {
        override fun onPageFinished(view: WebView, url: String?) {
            view.evaluateJavascript("localStorage.getItem('mathpad:docs:v2')") { result ->
                view.destroy()
                // El resultado llega codificado como JSON: una cadena entre comillas o null.
                once(runCatching { JSONTokener(result).nextValue() as? String }.getOrNull())
            }
        }
    }
    web.loadDataWithBaseURL("https://localhost/", "<html></html>", "text/html", "utf-8", null)
}
