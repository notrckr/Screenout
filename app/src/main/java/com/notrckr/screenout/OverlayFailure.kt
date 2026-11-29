package com.notrckr.screenout

/** Short, single-line description of an overlay failure for a notification. */
internal object OverlayFailure {
    fun describe(error: Throwable, limit: Int = 160): String {
        val root = generateSequence(error) { it.cause }.last()
        val text = if (root === error) {
            format(error)
        } else {
            "${format(error)} (${format(root)})"
        }
        return truncate(text, limit)
    }

    private fun format(error: Throwable): String {
        val message = error.message?.trim()?.replace(Regex("\\s+"), " ").orEmpty()
        return if (message.isEmpty()) error.javaClass.simpleName else "${error.javaClass.simpleName}: $message"
    }

    private fun truncate(text: String, limit: Int): String {
        if (text.length <= limit) return text
        if (limit < 2) return text.take(limit)
        return text.take(limit - 1).trimEnd() + "…"
    }
}
