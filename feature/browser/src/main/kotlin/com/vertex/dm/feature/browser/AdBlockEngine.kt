package com.vertex.dm.feature.browser

import java.net.URI

/**
 * Zero-dependency host-based ad, tracker, and popup blocker (BROWSER-05).
 *
 * Uses exact and subdomain suffix matching against a curated core blocklist
 * so sub-resources from known ad/telemetry networks are blocked cleanly with
 * an empty 204 response without breaking normal page navigation.
 */
object AdBlockEngine {

    private val blockedDomains: Set<String> = setOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "google-analytics.com",
        "googletagmanager.com",
        "adservice.google.com",
        "pagead2.googlesyndication.com",
        "ads.pubmatic.com",
        "adnxs.com",
        "criteo.com",
        "criteo.net",
        "outbrain.com",
        "taboola.com",
        "scorecardresearch.com",
        "quantserve.com",
        "amazon-adsystem.com",
        "adsrvr.org",
        "rubiconproject.com",
        "openx.net",
        "casalemedia.com",
        "moatads.com",
        "popads.net",
        "popcash.net",
        "propellerads.com",
        "exoclick.com",
        "juicyads.com",
        "revcontent.com",
        "mgid.com",
        "zedo.com",
        "adform.net",
        "adroll.com",
        "branch.io",
        "appsflyer.com",
        "hotjar.com",
        "mixpanel.com",
        "segment.io",
        "amplitude.com",
        "facebook.net",
        "connect.facebook.net",
        "pixel.facebook.com",
        "analytics.tiktok.com",
        "ads.twitter.com",
        "static.ads-twitter.com",
        "bat.bing.com",
        "mc.yandex.ru",
        "an.yandex.ru",
    )

    private val blockedPathHints = listOf(
        "/pagead/",
        "/adserver/",
        "/popunder",
        "/banner_ad",
    )

    fun extractHost(url: String): String? = runCatching {
        URI(url).host?.lowercase()?.trimEnd('.')
    }.getOrNull()

    fun shouldBlock(
        requestUrl: String,
        enabled: Boolean,
        whitelistedHosts: Set<String> = emptySet(),
        pageHost: String? = null,
    ): Boolean {
        if (!enabled) return false
        if (pageHost != null && pageHost.lowercase() in whitelistedHosts) return false
        val host = extractHost(requestUrl) ?: return false
        if (host in whitelistedHosts) return false
        if (matchesDomain(host)) return true
        val lower = requestUrl.lowercase()
        return blockedPathHints.any { lower.contains(it) }
    }

    internal fun matchesDomain(host: String): Boolean {
        if (host in blockedDomains) return true
        var idx = host.indexOf('.')
        while (idx > 0 && idx < host.lastIndex) {
            val suffix = host.substring(idx + 1)
            if (suffix in blockedDomains) return true
            idx = host.indexOf('.', idx + 1)
        }
        return false
    }
}
