package org.wordpress.android.util.analytics

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private val SCHEME_PREFIX = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*://")

/**
 * A site identifier for analytics: the host, lowercased and with its domain masked, plus any
 * non-default port. Scheme, `www.`, a trailing dot, path, userinfo, query and fragment are all
 * dropped, and an internationalised host is converted to its punycode form, so the address typed
 * on the login screen and the `site_url` the callback carries collapse to one value per site, and
 * nothing typed into the field ships unmasked. A host that isn't a domain name (an IP address,
 * a single label, anything that doesn't parse) yields "" rather than the raw input.
 *
 * Parsed with okhttp's HttpUrl rather than UrlUtils.getHost, which is backed by android.net.Uri
 * and throws under the plain-JUnit runner this is tested with.
 */
fun maskSiteUrl(url: String): String {
    val trimmed = url.trim()
    val parsed = (if (SCHEME_PREFIX.containsMatchIn(trimmed)) trimmed else "https://$trimmed").toHttpUrlOrNull()
    val host = parsed?.host?.removePrefix("www.")?.trimEnd('.').orEmpty()
    val dotIndex = host.lastIndexOf('.')
    val isDomainName = dotIndex > 0 && ':' !in host && !host.substring(dotIndex + 1).all { it.isDigit() }
    if (parsed == null || !isDomainName) return ""
    val domain = host.substring(0, dotIndex)
    val maskedDomain = when {
        domain.length <= 2 -> "x".repeat(domain.length)
        else -> domain.first() +
            "x".repeat(domain.length - 2) +
            domain.last()
    }
    val port = if (parsed.port == HttpUrl.defaultPort(parsed.scheme)) "" else ":${parsed.port}"
    return maskedDomain + host.substring(dotIndex) + port
}
