package ly.anoma.hex.keyboard

import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder

internal object TextToolLinks {
    private val hiddenUrlCharacters = Regex("""[\p{Cc}\p{Cf}\p{Z}]""")
    private val trackers = setOf(
        "utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content", "utm_id",
        "utm_source_platform", "utm_creative_format", "utm_marketing_tactic",
        "gclid", "dclid", "gclsrc", "fbclid", "msclkid", "ttclid", "twclid", "igshid", "mc_cid", "mc_eid",
    )
    private val sensitiveKeys = setOf(
        "sig", "signature", "token", "access_token", "auth", "auth_token", "hmac", "hash", "key",
        "key-pair-id", "policy", "jwt", "code", "expires", "expiry", "credential", "sso", "oauth_token", "signed",
    )
    private val sensitivePart = Regex("""(?:^|[-_.])(?:sig|signature|token|secret|hmac|auth|signed|credential)(?:$|[-_.])""")
    private val signingPrefixes = listOf("x-amz-", "x-goog-", "x-ms-", "oauth_")

    private fun webUri(text: String): URI? {
        if (hiddenUrlCharacters.containsMatchIn(text)) return null
        val uri = try { URI(text) } catch (_: URISyntaxException) { return null }
        if (uri.scheme?.lowercase() !in setOf("http", "https") || uri.host == null ||
            uri.rawUserInfo != null || uri.port > 65_535) return null
        return uri
    }

    fun host(text: String): String? = webUri(text.trim())?.host?.lowercase()

    /** shortcut: only known signed-link markers, expand coverage when specific providers can be tested. */
    fun withoutTrackers(text: String): String? = cleanLink(text) {}

    fun removedParameters(text: String): List<String> = buildList {
        cleanLink(text) { add(it) }
    }

    private fun cleanLink(text: String, removed: (String) -> Unit): String? {
        val candidate = text.trim()
        val uri = webUri(candidate) ?: return null
        val query = uri.rawQuery ?: return text
        // Some servers treat semicolons as query separators. Do not guess how to split those URLs.
        if (';' in query) return text
        val parameters = query.split('&').map { raw ->
            val key = URLDecoder.decode(raw.substringBefore('='), "UTF-8").lowercase()
            key to raw
        }
        if (parameters.any { (key, _) ->
                key in sensitiveKeys || sensitivePart.containsMatchIn(key) || signingPrefixes.any(key::startsWith)
            }) return text
        val remaining = parameters.filterNot { (key, raw) ->
            if (key in trackers) { removed(raw); true } else false
        }
        if (remaining.size == parameters.size) return text

        // Use the original bytes, including escapes, query order, duplicate keys and fragment.
        val queryStart = candidate.indexOf('?')
        val queryEnd = candidate.indexOf('#', startIndex = queryStart).let { if (it < 0) candidate.length else it }
        val cleaned = candidate.substring(0, queryStart) +
            remaining.joinToString("&") { it.second }.let { if (remaining.isEmpty()) "" else "?$it" } +
            candidate.substring(queryEnd)
        val start = text.indexOf(candidate)
        return text.replaceRange(start, start + candidate.length, cleaned)
    }

    /** Accepts a URL on its own, or a plain-text label on the line above the URL. */
    fun markdownLink(text: String): String? {
        val lines = text.trim().lines()
        if (lines.size !in 1..2) return null
        val uri = webUri(lines.last().trim()) ?: return null
        val label = if (lines.size == 2) lines.first().trim() else uri.host
        if (label.isEmpty()) return null
        return "[${TextTools.escapeMarkdown(label)}](<${uri.toASCIIString()}>)"
    }

    private val emails = Regex("""(?<![\w.!#$%&'*+/=?^_`{|}~@-])[\p{L}\p{N}.!#$%&'*+/=?^_`{|}~-]{1,64}@(?:[\p{L}\p{N}](?:[\p{L}\p{N}-]{0,61}[\p{L}\p{N}])?\.){1,8}[\p{L}]{2,63}(?![\p{L}\p{N}-]|\.[\p{L}\p{N}])""")
    private val phones = Regex("""(?<![\p{L}\d+])(?:\+[1-9][0-9]{0,2}[ .-]?(?:\([0-9]{2,4}\)|[0-9])[ .-]?(?:[0-9][ .-]?){5,13}[0-9]|(?:\([0-9]{3}\)[ .-]?|[0-9]{3}[ .-])[0-9]{3}[ .-][0-9]{4})(?![\p{L}\d]|[ .-][0-9])""")
    private val cards = Regex("""(?<![0-9])(?<![0-9][ -])(?:[0-9][ -]?){12,18}[0-9](?![0-9]|[ -][0-9])""")
    private val links = Regex("""(?i)\bhttps?://[^\s<>"\p{Cc}]{1,16384}+""")

    fun redactEmails(text: String) = emails.replace(text, "[email]")

    // shortcut: international +numbers and formatted 10-digit numbers; local formats vary by country.
    fun redactPhones(text: String) = phones.replace(text) { match ->
        if (match.value.count { it in '0'..'9' } in 7..15) "[phone]" else match.value
    }

    fun redactCards(text: String) = cards.replace(text) { match ->
        val digits = match.value.filter { it in '0'..'9' }
        val sum = digits.reversed().mapIndexed { index, char ->
            val digit = char - '0'
            if (index % 2 == 0) digit else if (digit > 4) digit * 2 - 9 else digit * 2
        }.sum()
        if (sum % 10 == 0 && digits.any { it != '0' }) "[card]" else match.value
    }

    fun redactLinks(text: String) = links.replace(text) { match ->
        "[link]" + match.value.takeLastWhile { it in ".,;!?)" }
    }

    fun redact(text: String) = redactPhones(redactCards(redactEmails(redactLinks(text))))
}
