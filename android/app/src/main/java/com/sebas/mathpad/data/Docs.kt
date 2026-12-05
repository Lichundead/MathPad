package com.sebas.mathpad.data

import org.json.JSONArray
import org.json.JSONObject

// Mismo formato que «mathpad:docs:v2» de la versión web: migrar es copiar el texto.
// Los id de documento son Double porque la web los hacía con Date.now() + Math.random().
data class Line(val id: Int, val rawText: String, val isText: Boolean) {
    val hasText get() = rawText.isNotBlank()
}

data class Doc(val id: Double, val name: String, val lines: List<Line>, val counter: Int)

data class AppState(val docs: List<Doc>, val activeDocId: Double, val studentCode: String) {
    val activeDoc: Doc get() = docs.first { it.id == activeDocId }
}

fun newDoc(name: String) = Doc(System.currentTimeMillis() + Math.random(), name, emptyList(), 1)

fun emptyState(): AppState = newDoc("Procedimiento 1").let { AppState(listOf(it), it.id, "") }

fun AppState.toJson(): String = JSONObject()
    .put("docs", JSONArray(docs.map { d ->
        JSONObject().put("id", d.id).put("name", d.name).put("counter", d.counter)
            .put("lines", JSONArray(d.lines.map { l ->
                JSONObject().put("id", l.id).put("rawText", l.rawText).put("type", if (l.isText) "text" else "math")
            }))
    }))
    .put("activeDocId", activeDocId)
    .put("studentCode", studentCode)
    .toString()

// Tolerante: lo guardado viene de versiones anteriores. Un campo raro no tumba la app;
// un JSON ilegible devuelve null y quien llama decide (nunca sobrescribir a ciegas).
fun parseState(json: String?): AppState? {
    val o = runCatching { JSONObject(json ?: return null) }.getOrNull() ?: return null
    val arr = o.optJSONArray("docs") ?: return null
    val docs = (0 until arr.length()).mapNotNull { i ->
        val d = arr.optJSONObject(i) ?: return@mapNotNull null
        val ls = d.optJSONArray("lines") ?: JSONArray()
        val lines = (0 until ls.length()).mapNotNull { j ->
            val l = ls.optJSONObject(j) ?: return@mapNotNull null
            Line(l.optInt("id", j + 1), l.str("rawText", ""), l.optString("type") == "text")
        }
        Doc(
            d.optDouble("id", i.toDouble()),
            d.str("name", "Procedimiento ${i + 1}").ifBlank { "Procedimiento ${i + 1}" },
            lines,
            maxOf(d.optInt("counter", 1), (lines.maxOfOrNull { it.id } ?: 0) + 1)
        )
    }
    if (docs.isEmpty()) return null
    val active = o.optDouble("activeDocId").takeIf { id -> docs.any { it.id == id } } ?: docs[0].id
    return AppState(docs, active, o.str("studentCode", ""))
}

// optString devuelve «null» como texto si el valor es JSON null.
private fun JSONObject.str(key: String, fallback: String) = if (isNull(key)) fallback else optString(key, fallback)
