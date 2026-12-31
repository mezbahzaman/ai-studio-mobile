package com.aistudiomobile.app

/**
 * Pure, Android-free helpers so the security- and naming-critical logic can be
 * unit tested on the JVM.
 */
internal object AppLogic {

    /**
     * Hosts allowed to load inside the app's WebView. Exact matches only:
     * wildcard suffixes such as *.googleusercontent.com serve user content and
     * must not inherit the signed-in shell, the JS bridge, or cookies.
     * Everything else opens in a Custom Tab.
     */
    val INTERNAL_HOSTS = setOf(
        "aistudio.google.com",
        "accounts.google.com",
        "accounts.youtube.com",
        "myaccount.google.com",
        "ogs.google.com",
        "apis.google.com",
        "drive.google.com",
        "docs.google.com",
        "support.google.com"
    )

    /** Origins allowed to use the microphone/camera through the WebView. */
    val MEDIA_PERMISSION_HOSTS = setOf("aistudio.google.com")

    fun isInternalHost(host: String?): Boolean {
        if (host.isNullOrBlank()) return false
        return INTERNAL_HOSTS.contains(host.lowercase().trimEnd('.'))
    }

    fun isSecureInternalUrl(scheme: String?, host: String?, port: Int = -1): Boolean =
        scheme.equals("https", ignoreCase = true) &&
            (port == -1 || port == 443) &&
            isInternalHost(host)

    fun isMediaPermissionOrigin(scheme: String?, host: String?, port: Int = -1): Boolean =
        isSecureInternalUrl(scheme, host, port) &&
            !host.isNullOrBlank() &&
            MEDIA_PERMISSION_HOSTS.contains(host.lowercase().trimEnd('.'))

    private val ILLEGAL_FILENAME_CHARS = Regex("[\\\\/:*?\"<>|\\u0000-\\u001F\\u007F]")

    /**
     * Turns an untrusted download name into a single safe file name: no path
     * separators, no traversal, no control characters. Unicode letters (for
     * example Bengali file names) are preserved.
     */
    fun sanitizeDownloadName(raw: String?, fallback: String = "download"): String {
        var name = (raw ?: "")
            .replace(ILLEGAL_FILENAME_CHARS, "_")
            .trim()
            .trim('.')
            .trim()
        if (name.length > 120) {
            val dot = name.lastIndexOf('.')
            val extension = if (dot > 0 && name.length - dot <= 10) name.substring(dot) else ""
            name = name.substring(0, 120 - extension.length).trim() + extension
        }
        return name.ifBlank { fallback }
    }

    /** Builds a download file name from a page title and a MIME extension. */
    fun fileNameFromTitle(title: String?, extension: String?): String {
        val base = sanitizeDownloadName(title)
        val hasExtension = base.contains('.') &&
            base.substringAfterLast('.', "").length in 1..5
        return when {
            hasExtension -> base
            !extension.isNullOrBlank() -> "$base.${extension.lowercase()}"
            else -> base
        }
    }

    /**
     * Normalizes a file input's accept list into MIME types Android's picker
     * understands. Pages may give extensions (".pdf") instead of MIME types;
     * passing those through as intent types makes the picker show nothing.
     */
    fun mimeTypesForAccept(acceptTypes: List<String>, extensionToMime: (String) -> String?): List<String> {
        val result = linkedSetOf<String>()
        for (raw in acceptTypes) {
            for (part in raw.split(',')) {
                val token = part.trim().lowercase()
                if (token.isEmpty()) continue
                when {
                    token.contains('/') -> result.add(token)
                    token.startsWith('.') ->
                        extensionToMime(token.removePrefix("."))?.let { result.add(it.lowercase()) }
                    else -> extensionToMime(token)?.let { result.add(it.lowercase()) }
                }
            }
        }
        return result.toList()
    }

    /** True when an accept list (MIME types, after normalization) wants images/video. */
    fun acceptWants(acceptTypes: List<String>, kind: String): Boolean {
        if (acceptTypes.isEmpty()) return true
        return acceptTypes.any { it == "*/*" || it == "$kind/*" || it.startsWith("$kind/") }
    }

    /** Constant-time equality for the in-app sign-out shortcut token. */
    fun tokensMatch(expected: String?, actual: String?): Boolean {
        if (expected.isNullOrEmpty() || actual.isNullOrEmpty()) return false
        val left = expected.toByteArray(Charsets.UTF_8)
        val right = actual.toByteArray(Charsets.UTF_8)
        if (left.size != right.size) return false
        var diff = 0
        for (index in left.indices) {
            diff = diff or (left[index].toInt() xor right[index].toInt())
        }
        return diff == 0
    }
}
