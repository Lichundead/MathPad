package com.sebas.mathpad

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import com.sebas.mathpad.data.AppState
import com.sebas.mathpad.data.DocStore
import com.sebas.mathpad.data.emptyState
import com.sebas.mathpad.data.parseState
import com.sebas.mathpad.data.readLegacyStorage
import java.io.File

class MainActivity : ComponentActivity() {
    private val state = mutableStateOf<AppState?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val store = DocStore(this)
        state.value = store.load()

        if (state.value == null) {
            val start = { json: String? ->
                val s = parseState(json) ?: emptyState()
                store.save(s)
                state.value = s
            }
            if (store.exists) {
                // Ilegible: se aparta, nunca se pisa. Así aún se puede recuperar a mano.
                File(filesDir, "docs.json").renameTo(File(filesDir, "docs.bad-${System.currentTimeMillis()}.json"))
                start(null)
            } else {
                readLegacyStorage(this, start)   // primer arranque tras la v0.0.x
            }
        }

        setContent {
            MaterialTheme {
                Text(state.value?.docs?.joinToString { "${it.name} (${it.lines.size})" } ?: "…",
                    Modifier.safeDrawingPadding())
            }
        }
    }
}
