package com.example.brain

import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed interface DeterministicMatch {
    data class LocalAnswer(val text: String) : DeterministicMatch
    data class ToolRequest(val name: String, val argsJson: String) : DeterministicMatch
    data class InAppWindowRequest(val urlOrQuery: String, val title: String, val kind: String) : DeterministicMatch
}

object DeterministicRouter {
    private val brightnessRegex = Regex("""(?:brillo).{0,16}?(\d{1,3})""", RegexOption.IGNORE_CASE)
    private val volumeRegex = Regex("""(?:volumen).{0,16}?(\d{1,3})""", RegexOption.IGNORE_CASE)
    private val youtubeSearchRegex = Regex(
        """(?:busca|buscar|pon|poner|reproduce|reproducir|ver)\s+(.+?)\s+en\s+youtube""",
        RegexOption.IGNORE_CASE
    )
    private val youtubeDirectRegex = Regex(
        """(?:abre|abrir|inicia|iniciar|pon|poner|muestra|mostrar)\s+youtube(?:\s+(.+))?""",
        RegexOption.IGNORE_CASE
    )

    fun tryMatch(input: String): DeterministicMatch? {
        val text = input.trim().lowercase(Locale.ROOT)
        if (text.contains("qué hora") || text.contains("que hora") || text == "hora") {
            val fmt = SimpleDateFormat("HH:mm", Locale.forLanguageTag("es-419"))
            return DeterministicMatch.LocalAnswer("Son las ${fmt.format(Date())}, jefe.")
        }
        youtubeSearchRegex.find(input.trim())?.let { match ->
            val q = match.groupValues[1].trim()
            if (q.isNotBlank()) {
                return DeterministicMatch.InAppWindowRequest(
                    urlOrQuery = q,
                    title = "YouTube · ${q.take(20)}",
                    kind = "youtube"
                )
            }
        }
        youtubeDirectRegex.find(input.trim())?.let { match ->
            val extra = match.groupValues.getOrNull(1).orEmpty().trim()
            return DeterministicMatch.InAppWindowRequest(
                urlOrQuery = extra.ifBlank { "youtube" },
                title = if (extra.isBlank()) "YouTube" else "YouTube · ${extra.take(20)}",
                kind = "youtube"
            )
        }
        brightnessRegex.find(text)?.let { match ->
            val pct = match.groupValues[1].toIntOrNull()?.coerceIn(0, 100) ?: return null
            val raw = (pct * 255) / 100
            return DeterministicMatch.ToolRequest(
                name = "set_brightness",
                argsJson = JSONObject().put("value", raw).toString()
            )
        }
        volumeRegex.find(text)?.let { match ->
            val pct = match.groupValues[1].toIntOrNull()?.coerceIn(0, 100) ?: return null
            return DeterministicMatch.ToolRequest(
                name = "set_volume",
                argsJson = JSONObject().put("stream", 3).put("percent", pct).toString()
            )
        }
        if (text.contains("no molestar")) {
            val mode = when {
                text.contains("desactiva") || text.contains("quita") || text.contains("apaga") -> "off"
                text.contains("alarma") -> "alarms_only"
                text.contains("silencio total") -> "total_silence"
                else -> "priority"
            }
            return DeterministicMatch.ToolRequest(
                name = "set_dnd",
                argsJson = JSONObject().put("mode", mode).toString()
            )
        }
        if (text.contains("enciende wifi") || text.contains("activa wifi")) {
            return DeterministicMatch.ToolRequest("toggle_wifi", JSONObject().put("enabled", true).toString())
        }
        if (text.contains("apaga wifi") || text.contains("desactiva wifi")) {
            return DeterministicMatch.ToolRequest("toggle_wifi", JSONObject().put("enabled", false).toString())
        }
        if (text.contains("enciende bluetooth") || text.contains("activa bluetooth")) {
            return DeterministicMatch.ToolRequest("toggle_bluetooth", JSONObject().put("enabled", true).toString())
        }
        if (text.contains("apaga bluetooth") || text.contains("desactiva bluetooth")) {
            return DeterministicMatch.ToolRequest("toggle_bluetooth", JSONObject().put("enabled", false).toString())
        }
        return null
    }
}
