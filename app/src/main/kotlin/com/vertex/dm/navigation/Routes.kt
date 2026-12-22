package com.vertex.dm.navigation

import android.net.Uri

/** Route constants shared by the nav host and deep links. */
object Routes {
    const val ONBOARDING = "onboarding"
    const val HOME = "home"
    const val FILES = "files"
    const val BROWSER = "browser"
    const val SETTINGS = "settings"
    const val ABOUT = "about"
    const val ADD = "add?url={url}&torrentUri={torrentUri}&bulkText={bulkText}"
    const val DETAILS = "details/{downloadId}"

    fun add(
        url: String? = null,
        torrentUri: String? = null,
        bulkText: String? = null,
    ): String {
        val encUrl = if (url.isNullOrBlank()) "" else Uri.encode(url)
        val encTorrent = if (torrentUri.isNullOrBlank()) "" else Uri.encode(torrentUri)
        val encBulk = if (bulkText.isNullOrBlank()) "" else Uri.encode(bulkText)
        return "add?url=$encUrl&torrentUri=$encTorrent&bulkText=$encBulk"
    }

    fun details(downloadId: Long): String = "details/$downloadId"
}
