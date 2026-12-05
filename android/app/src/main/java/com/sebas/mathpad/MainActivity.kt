package com.sebas.mathpad

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.runtime.snapshotFlow
import com.sebas.mathpad.data.AppState
import com.sebas.mathpad.data.DocStore
import com.sebas.mathpad.data.emptyState
import com.sebas.mathpad.data.mergeLegacy
import com.sebas.mathpad.data.parseState
import com.sebas.mathpad.data.readLegacyStorage
import com.sebas.mathpad.ui.EditorModel
import com.sebas.mathpad.ui.EditorScreen
import com.sebas.mathpad.ui.MathPadTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : ComponentActivity() {
    private lateinit var store: DocStore
    private var model: EditorModel? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        store = DocStore(this)
        val saved = store.load()
        // Existe mientras la migración desde la v0.0.x no haya podido leer sus datos.
        val pending = File(filesDir, "legacy-pending")
        when {
            saved != null -> {
                show(saved)
                if (pending.exists()) readLegacyStorage(this) { ok, json ->
                    if (!ok) return@readLegacyStorage
                    parseState(json)?.let { old -> model?.let { it.app = it.app.mergeLegacy(old) } }
                    pending.delete()
                }
            }
            store.exists -> {
                // Ilegible: se aparta, nunca se pisa. Así aún se puede recuperar a mano.
                File(filesDir, "docs.json").renameTo(File(filesDir, "docs.bad-${System.currentTimeMillis()}.json"))
                show(emptyState())
            }
            // Primer arranque tras la v0.0.x: sus procedimientos viven en el WebView.
            else -> {
                setContent { MathPadTheme { Loading() } }
                readLegacyStorage(this) { ok, json ->
                    if (!ok) pending.createNewFile()       // se reintenta en el próximo arranque
                    show(parseState(json) ?: emptyState())
                }
            }
        }
    }

    private fun show(initial: AppState) {
        store.save(initial)
        val m = EditorModel(initial)
        model = m
        setContent {
            MathPadTheme {
                // Se guarda 300 ms después del último cambio, fuera del hilo principal.
                LaunchedEffect(m) {
                    snapshotFlow { m.app }.drop(1).collectLatest {
                        delay(300)
                        withContext(Dispatchers.IO) { store.save(it) }
                    }
                }
                EditorScreen(m)
            }
        }
    }

    @Composable
    private fun Loading() = Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background), Alignment.Center) {
        CircularProgressIndicator()
    }

    // Al salir de la app no se espera a los 300 ms: Android puede matarla en segundo plano.
    override fun onStop() {
        super.onStop()
        model?.let { store.save(it.app) }
    }
}
