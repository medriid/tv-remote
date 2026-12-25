package com.mediumdev.tvremote.net

/** Links as a TV's apps understand them. */
object Links {
    private val url = Regex("https?://\\S+")
    private val video = Regex("[\\w-]{11}")

    /** The first link in a shared text, or null. */
    fun find(text: String): String? = url.find(text)?.value?.trimEnd('.', ',', ')', '"', '\'', '”')?.let(::forTv)

    /** YouTube's short addresses and Spotify's web pages open nothing on a TV: their long forms do. */
    fun forTv(link: String): String {
        val rest = link.substringAfter("://", "")
        val host = rest.substringBefore('/').substringBefore('?').removePrefix("www.").removePrefix("m.").lowercase()
        val path = rest.substringAfter('/', "").substringBefore('?').substringBefore('#').trim('/').split('/')
        val id = when {
            host == "youtu.be" -> path.firstOrNull()
            host.endsWith("youtube.com") && path.firstOrNull() in setOf("shorts", "live", "embed") -> path.getOrNull(1)
            else -> null
        }
        if (id != null && video.matches(id)) {
            val time = Regex("[?&](?:t|start)=(\\d+)").find(link)?.groupValues?.get(1)
            return "https://www.youtube.com/watch?v=$id" + (time?.let { "&t=$it" } ?: "")
        }
        if (host == "open.spotify.com") {
            val parts = path.filter { !it.startsWith("intl-") }
            if (parts.size >= 2) return "spotify:${parts[0]}:${parts[1]}"
        }
        return link
    }

    fun app(packageName: String) = "market://launch?id=$packageName"

    /** What someone typed for an app of their own: a package name or a link. */
    fun forApp(text: String): String? {
        val t = text.trim()
        return when {
            Regex("[a-zA-Z]\\w*(\\.[a-zA-Z]\\w*)+").matches(t) -> app(t)
            Regex("[a-zA-Z][\\w+.-]*:\\S+").matches(t) -> forTv(t)
            else -> null
        }
    }
}
