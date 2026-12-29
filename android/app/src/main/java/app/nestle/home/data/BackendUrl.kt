package app.nestle.home.data

import java.net.URI

object BackendUrl {
    /**
     * Returns the URL with a trailing slash, or null if it is unusable or unsafe.
     * Plain http is accepted only for hosts that cannot be reached over the internet.
     */
    fun normalize(input: String): String? {
        val trimmed = input.trim().trimEnd('/')
        if (trimmed.isEmpty()) return null
        val withScheme = if ("://" in trimmed) trimmed else "http://$trimmed"
        val uri = runCatching { URI(withScheme) }.getOrNull() ?: return null
        val host = uri.host ?: return null
        if (uri.userInfo != null || uri.query != null || uri.fragment != null) return null
        return when (uri.scheme) {
            "https" -> "$withScheme/"
            "http" -> "$withScheme/".takeIf { isPrivate(host) }
            else -> null
        }
    }

    private fun isPrivate(host: String): Boolean {
        if (host == "localhost" || host.endsWith(".local")) return true
        val parts = host.split('.').map { it.toIntOrNull() ?: return false }
        if (parts.size != 4 || parts.any { it !in 0..255 }) return false
        val (a, b) = parts
        return a == 10 || a == 127 || (a == 192 && b == 168) || (a == 172 && b in 16..31)
    }
}
