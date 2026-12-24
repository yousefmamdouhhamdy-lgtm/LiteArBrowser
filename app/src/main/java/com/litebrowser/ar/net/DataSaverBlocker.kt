package com.litebrowser.ar.net

import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicInteger

/**
 * Fast, lightweight ad, tracker, and telemetry domain blocker to save mobile data
 * and speed up page loads without pulling in heavy filter libraries.
 */
object DataSaverBlocker {

    val blockedCount = AtomicInteger(0)

    private val BLOCKED_HOSTS = hashSetOf(
        // Major ad networks
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "adservice.google.com",
        "pagead2.googlesyndication.com",
        "tpc.googlesyndication.com",
        "adnxs.com",
        "adsrvr.org",
        "advertising.com",
        "admob.com",
        "pubmatic.com",
        "rubiconproject.com",
        "openx.net",
        "criteo.com",
        "criteo.net",
        "taboola.com",
        "outbrain.com",
        "mgid.com",
        "revcontent.com",
        "propellerads.com",
        "popads.net",
        "popcash.net",
        "exoclick.com",
        "juicyads.com",
        "adsterra.com",
        "monetag.com",
        "hilltopads.net",
        "media.net",
        "yieldmo.com",
        "smartadserver.com",
        "casalemedia.com",
        "bidswitch.net",
        "33across.com",
        "indexww.com",
        "sharethrough.com",
        "amazon-adsystem.com",
        "ads.yahoo.com",
        "ads.twitter.com",
        "ads-twitter.com",
        "an.facebook.com",
        "connect.facebook.net",
        // Heavy trackers / analytics / session replay
        "google-analytics.com",
        "googletagmanager.com",
        "scorecardresearch.com",
        "quantserve.com",
        "hotjar.com",
        "mouseflow.com",
        "fullstory.com",
        "clarity.ms",
        "mixpanel.com",
        "segment.io",
        "segment.com",
        "amplitude.com",
        "sentry.io",
        "newrelic.com",
        "nr-data.net",
        "omtrdc.net",
        "demdex.net",
        "chartbeat.com",
        "chartbeat.net",
        "branch.io",
        "appsflyer.com",
        "adjust.com",
        "moatads.com",
        "doubleverify.com",
        "adsafeprotected.com",
        "onesignal.com",
        "pushengage.com",
        "cdn.cookielaw.org",
        "consent.cookiebot.com"
    )

    private val BLOCKED_HOST_KEYWORDS = listOf(
        "pagead",
        "adserver",
        "adtrack",
        "analytics",
        "telemetry",
        "doubleclick",
        "googlesyndication",
        "taboola",
        "outbrain"
    )

    private val EMPTY_BYTES = ByteArray(0)

    fun resetCounter() {
        blockedCount.set(0)
    }

    /**
     * Checks host (and parent domain suffixes) against the ad/tracker blocklist.
     * Deliberately skips core video CDNs so playback never breaks.
     */
    fun shouldBlockHost(rawHost: String?): Boolean {
        if (rawHost.isNullOrBlank()) return false
        val host = rawHost.lowercase().trimEnd('.')

        // Never block essential video/caption delivery hosts
        if (host.endsWith("googlevideo.com") ||
            host.endsWith("ytimg.com") ||
            host.endsWith("youtube.com") ||
            host.endsWith("vimeocdn.com") ||
            host.endsWith("tedcdn.com") ||
            host.endsWith("bbci.co.uk")
        ) {
            return false
        }

        // Exact match or parent domain match (e.g. stats.doubleclick.net -> doubleclick.net)
        var current = host
        while (current.contains('.')) {
            if (current in BLOCKED_HOSTS) return true
            val dot = current.indexOf('.')
            current = current.substring(dot + 1)
        }

        // Lightweight keyword heuristic for unknown ad subdomains
        return BLOCKED_HOST_KEYWORDS.any { host.contains(it) }
    }

    fun emptyResponse(): WebResourceResponse {
        blockedCount.incrementAndGet()
        return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(EMPTY_BYTES))
    }

    /**
     * Allow blocking heavy image payloads in extreme data-saver mode.
     */
    fun isImageUrl(path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        val clean = path.substringBefore('?').substringBefore('#').lowercase()
        return clean.endsWith(".jpg") ||
            clean.endsWith(".jpeg") ||
            clean.endsWith(".png") ||
            clean.endsWith(".webp") ||
            clean.endsWith(".gif") ||
            clean.endsWith(".avif") ||
            clean.endsWith(".bmp")
    }
}
