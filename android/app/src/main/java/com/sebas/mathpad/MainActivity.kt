package com.sebas.mathpad

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import com.sebas.mathpad.data.AppState
import com.sebas.mathpad.data.DocStore
import com.sebas.mathpad.data.emptyState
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
        when {
            saved != null -> show(saved)
            store.exists -> {
                // Ilegible: se aparta, nunca se pisa. Así aún se puede recuperar a mano.
                File(filesDir, "docs.json").renameTo(File(filesDir, "docs.bad-${System.currentTimeMillis()}.json"))
                show(emptyState())
            }
            // Primer arranque tras la v0.0.x: sus procedimientos viven en el WebView.
            else -> readLegacyStorage(this) { json -> show(parseState(json) ?: emptyState()) }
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
                EditorScreen(m, onDeliver = {})
            }
        }
    }

    // Al salir de la app no se espera a los 300 ms: Android puede matarla en segundo plano.
    override fun onStop() {
        super.onStop()
        model?.let { store.save(it.app) }
    }
}
