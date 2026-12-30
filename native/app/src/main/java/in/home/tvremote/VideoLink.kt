package `in`.home.tvremote

import java.net.URI

/** The YouTube video in some shared text, as a plain link without tracking, or null if there isn't one. */
fun videoLink(text: String): String? = Regex("""https?://[^\s<>"]+""").findAll(text).firstNotNullOfOrNull { found ->
    val url = runCatching { URI(found.value) }.getOrNull() ?: return@firstNotNullOfOrNull null
    val query = url.rawQuery.orEmpty().split('&').filter { '=' in it }.associate { it.substringBefore('=') to it.substringAfter('=') }
    val path = url.rawPath.orEmpty()
    val id = when (url.host.orEmpty().lowercase().replace(Regex("^(www|m|music)\\."), "")) {
        "youtu.be" -> path.drop(1)
        "youtube.com" -> query["v"] ?: Regex("^/(?:shorts|live|embed)/([^/]+)").find(path)?.groupValues?.get(1)
        else -> null
    }
    if (id == null || !Regex("[\\w-]{11}").matches(id)) return@firstNotNullOfOrNull null
    val from = query["t"]?.takeIf { Regex("[\\dhms]+").matches(it) }
    "https://www.youtube.com/watch?v=$id" + if (from != null) "&t=$from" else ""
}

/** A network device's own address, however it was typed, or null. */
fun readHardwareAddress(typed: String): String? {
    val digits = typed.trim().uppercase().filterNot { it in ":-. " }
    if (!Regex("[0-9A-F]{12}").matches(digits) || digits.all { it == '0' } || digits.substring(0, 2).toInt(16) % 2 == 1) return null // odd ones are for groups
    return digits.chunked(2).joinToString(":")
}
