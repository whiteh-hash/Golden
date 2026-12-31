package com.example.ui.windows

import android.net.Uri

enum class InAppWindowKind {
    YOUTUBE,
    WEB
}

data class FloatingWindowState(
    val id: String,
    val title: String,
    val url: String,
    val kind: InAppWindowKind,
    val xDp: Float = 16f,
    val yDp: Float = 88f,
    val widthDp: Float = 328f,
    val heightDp: Float = 264f,
    val isMinimized: Boolean = false,
    val isMaximized: Boolean = false,
    val zIndex: Int = 1,
    val autoPlay: Boolean = false,
    val loadSeq: Int = 1
)

object InAppUrlResolver {
    private val youtubeIdRegex = Regex("""(?:youtu\.be/|youtube\.com/(?:watch\?v=|embed/|shorts/|live/))([A-Za-z0-9_-]{6,15})""")

    fun resolve(rawInput: String, preferredKind: InAppWindowKind = InAppWindowKind.WEB): Pair<String, InAppWindowKind> {
        val trimmed = rawInput.trim()
        val ytMatch = youtubeIdRegex.find(trimmed)
        if (ytMatch != null) {
            val videoId = ytMatch.groupValues[1]
            return "https://m.youtube.com/watch?v=$videoId" to InAppWindowKind.YOUTUBE
        }
        if (preferredKind == InAppWindowKind.YOUTUBE || trimmed.equals("youtube", ignoreCase = true)) {
            if (trimmed.startsWith("https://")) {
                return trimmed to InAppWindowKind.YOUTUBE
            }
            val cleanedQuery = trimmed
                .replace(Regex("^(?:youtube|yt)\\s*", RegexOption.IGNORE_CASE), "")
                .trim()
            return if (cleanedQuery.isBlank()) {
                "https://m.youtube.com" to InAppWindowKind.YOUTUBE
            } else {
                "https://m.youtube.com/results?search_query=${Uri.encode(cleanedQuery)}" to InAppWindowKind.YOUTUBE
            }
        }
        if (trimmed.startsWith("https://")) {
            val kind = if (trimmed.contains("youtube.com", ignoreCase = true) || trimmed.contains("youtu.be", ignoreCase = true)) {
                InAppWindowKind.YOUTUBE
            } else {
                InAppWindowKind.WEB
            }
            return trimmed to kind
        }
        if (trimmed.startsWith("http://")) {
            return trimmed.replaceFirst("http://", "https://") to InAppWindowKind.WEB
        }
        return "https://lite.duckduckgo.com/lite/?q=${Uri.encode(trimmed)}" to InAppWindowKind.WEB
    }
}
