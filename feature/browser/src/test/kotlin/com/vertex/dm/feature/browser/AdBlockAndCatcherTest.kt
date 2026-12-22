package com.vertex.dm.feature.browser

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class AdBlockAndCatcherTest {

    @Test
    fun `adblock blocks known ad domains and subdomains while respecting whitelist`() {
        assertThat(AdBlockEngine.shouldBlock("https://ads.doubleclick.net/pixel.js", enabled = true)).isTrue()
        assertThat(AdBlockEngine.shouldBlock("https://cdn.example.org/video.mp4", enabled = true)).isFalse()
        assertThat(
            AdBlockEngine.shouldBlock(
                "https://ads.doubleclick.net/pixel.js",
                enabled = true,
                whitelistedHosts = setOf("news.example.org"),
                pageHost = "news.example.org",
            ),
        ).isFalse()
    }

    @Test
    fun `direct download catcher ignores html and php pages with query strings`() {
        assertThat(isDirectDownloadUrl("https://example.com/index.html")).isFalse()
        assertThat(isDirectDownloadUrl("https://example.com/page.htm?ref=home")).isFalse()
        assertThat(isDirectDownloadUrl("https://example.com/download.php?id=5")).isFalse()
        assertThat(isDirectDownloadUrl("https://example.com/archive.zip?token=123")).isTrue()
        assertThat(isDirectDownloadUrl("https://example.com/master.m3u8?exp=999")).isTrue()
        assertThat(isDirectDownloadUrl("https://example.com/ubuntu.torrent")).isTrue()
    }
}
