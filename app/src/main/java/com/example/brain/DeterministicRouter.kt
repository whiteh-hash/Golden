package com.example.brain

import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed interface DeterministicMatch {
    data class LocalAnswer(val text: String) : DeterministicMatch
    data class ToolRequest(val name: String, val argsJson: String) : DeterministicMatch
    data class InAppWindowRequest(
        val urlOrQuery: String,
        val title: String,
        val kind: String,
        val autoPlay: Boolean = false
    ) : DeterministicMatch
}

object DeterministicRouter {
    private val wakePrefixRegex = Regex(
        """^(?:oye\s+)?(?:capit[aá]n|capitaine)[,:\s]+""",
        RegexOption.IGNORE_CASE
    )
    private val brightnessRegex = Regex("""(?:brillo).{0,16}?(\d{1,3})""", RegexOption.IGNORE_CASE)
    private val volumeRegex = Regex("""(?:volumen).{0,16}?(\d{1,3})""", RegexOption.IGNORE_CASE)

    private val openYtSearchPlayRegex = Regex(
        """(?:abre|abrir|inicia|iniciar|ve\s+a|entra\s+a)\s+youtube[,\s]+(?:y\s+)?(?:busca|buscar|pon|poner|reproduce|reproducir)\s+(.+)""",
        RegexOption.IGNORE_CASE
    )
    private val ytSearchPlayRegex = Regex(
        """(?:busca|buscar|pon|poner|reproduce|reproducir|ver)\s+(.+?)\s+en\s+youtube(?:\s+y\s+(?:reprod[uú]cel[oa]|ponl[oa]|esc[uú]chal[oa]))?""",
        RegexOption.IGNORE_CASE
    )
    private val directMusicPlayRegex = Regex(
        """^(?:pon|poner|ponme|reproduce|reproducir|toca|escucha|escuchar)\s+(?:la\s+|una\s+|algo\s+de\s+)?(?:m[uú]sica|canci[oó]n|tema|rolita|video|v[ií]deo|pista)?\s*(?:de\s+)?(.+)$""",
        RegexOption.IGNORE_CASE
    )
    private val youtubeDirectRegex = Regex(
        """^(?:abre|abrir|inicia|iniciar|muestra|mostrar)\s+youtube(?:\s+(.+))?$""",
        RegexOption.IGNORE_CASE
    )
    private val trailingPlayRegex = Regex(
        """[,\s]+(?:y\s+)?(?:reprod[uú]cel[oa]|ponl[oa]|d[aá]le\s+play|empieza\s+a\s+reproducir(?:l[oa])?|que\s+se\s+reproduzca|en\s+reproducci[oó]n)\s*[.!?]*$""",
        RegexOption.IGNORE_CASE
    )
    private val leadingFillerRegex = Regex(
        """^(?:la\s+m[uú]sica\s+de\s+|m[uú]sica\s+de\s+|una\s+canci[oó]n\s+de\s+|la\s+canci[oó]n\s+de\s+|canci[oó]n\s+de\s+|el\s+video\s+de\s+|el\s+v[ií]deo\s+de\s+|algo\s+de\s+|a\s+)""",
        RegexOption.IGNORE_CASE
    )
    private val nonMusicWords = setOf(
        "no molestar", "wifi", "bluetooth", "brillo", "volumen", "informe", "briefing",
        "alarma", "ajustes", "configuración", "configuracion", "noticias", "clima",
        "youtube", "whatsapp", "spotify", "instagram", "tiktok", "chrome"
    )

    fun tryMatch(rawInput: String): DeterministicMatch? {
        val original = rawInput.trim().replace(wakePrefixRegex, "").trim()
        if (original.isEmpty()) return null
        val text = original.lowercase(Locale.ROOT)

        if (text.contains("qué hora") || text.contains("que hora") || text == "hora") {
            val fmt = SimpleDateFormat("HH:mm", Locale.forLanguageTag("es-419"))
            return DeterministicMatch.LocalAnswer("Son las ${fmt.format(Date())}, jefe.")
        }

        openYtSearchPlayRegex.find(original)?.let { match ->
            val rawQuery = match.groupValues[1]
            val wantsPlay = containsPlayIntent(original)
            val cleaned = cleanMusicQuery(rawQuery)
            if (cleaned.isNotBlank()) {
                return DeterministicMatch.InAppWindowRequest(
                    urlOrQuery = cleaned,
                    title = "YouTube · ${cleaned.take(22)}",
                    kind = "youtube",
                    autoPlay = wantsPlay
                )
            }
        }

        ytSearchPlayRegex.find(original)?.let { match ->
            val rawQuery = match.groupValues[1]
            val wantsPlay = containsPlayIntent(original) || text.startsWith("pon") || text.startsWith("reproduce")
            val cleaned = cleanMusicQuery(rawQuery)
            if (cleaned.isNotBlank()) {
                return DeterministicMatch.InAppWindowRequest(
                    urlOrQuery = cleaned,
                    title = "YouTube · ${cleaned.take(22)}",
                    kind = "youtube",
                    autoPlay = wantsPlay
                )
            }
        }

        youtubeDirectRegex.find(original)?.let { match ->
            val extra = cleanMusicQuery(match.groupValues.getOrNull(1).orEmpty())
            val wantsPlay = extra.isNotBlank() && containsPlayIntent(original)
            return DeterministicMatch.InAppWindowRequest(
                urlOrQuery = extra.ifBlank { "youtube" },
                title = if (extra.isBlank()) "YouTube" else "YouTube · ${extra.take(22)}",
                kind = "youtube",
                autoPlay = wantsPlay
            )
        }

        directMusicPlayRegex.find(original)?.let { match ->
            val isExplicitPlay = text.startsWith("reproduce") ||
                text.startsWith("toca") ||
                text.contains("música") ||
                text.contains("musica") ||
                text.contains("canción") ||
                text.contains("cancion") ||
                text.contains("video") ||
                text.contains("vídeo") ||
                text.contains("tema") ||
                text.contains("algo de")
            if (isExplicitPlay) {
                val cleaned = cleanMusicQuery(match.groupValues[1])
                val lowerCleaned = cleaned.lowercase(Locale.ROOT)
                if (cleaned.length >= 2 && nonMusicWords.none { lowerCleaned == it || lowerCleaned.startsWith("$it ") }) {
                    return DeterministicMatch.InAppWindowRequest(
                        urlOrQuery = cleaned,
                        title = "YouTube · ${cleaned.take(22)}",
                        kind = "youtube",
                        autoPlay = true
                    )
                }
            }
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

    private fun containsPlayIntent(raw: String): Boolean {
        val lower = raw.lowercase(Locale.ROOT)
        return listOf("reprod", "pon ", "ponlo", "ponla", "toca", "escucha", "play", "música", "musica", "canción", "cancion")
            .any { lower.contains(it) }
    }

    private fun cleanMusicQuery(raw: String): String {
        var result = raw.trim().trimEnd('.', '!', '?', ',')
        result = result.replace(trailingPlayRegex, "").trim()
        result = result.replace(Regex("""\ben\s+youtube\b""", RegexOption.IGNORE_CASE), "").trim()
        result = result.replace(leadingFillerRegex, "").trim()
        return result.trim(' ', ',', '.')
    }
}
