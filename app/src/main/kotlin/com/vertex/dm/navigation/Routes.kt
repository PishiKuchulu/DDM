package com.vertex.dm.navigation

/** Route constants shared by the nav host and deep links. */
object Routes {
    const val ONBOARDING = "onboarding"
    const val HOME = "home"
    const val FILES = "files"
    const val BROWSER = "browser"
    const val SETTINGS = "settings"
    const val ABOUT = "about"
    const val ADD = "add?url={url}"
    const val DETAILS = "details/{downloadId}"

    fun add(url: String? = null): String =
        if (url.isNullOrBlank()) "add?url=" else "add?url=" + android.net.Uri.encode(url)

    fun details(downloadId: Long): String = "details/$downloadId"
}
