package com.vertex.dm.service.download

/**
 * Intent contract of [DownloadService]. Helpers build directed intents so the
 * rest of the app never touches the service class directly.
 */
object DownloadServiceCommands {

    const val ACTION_START = "com.vertex.dm.action.START"
    const val ACTION_PAUSE = "com.vertex.dm.action.PAUSE"
    const val ACTION_RESUME = "com.vertex.dm.action.RESUME"
    const val ACTION_CANCEL = "com.vertex.dm.action.CANCEL"
    const val ACTION_RETRY = "com.vertex.dm.action.RETRY"
    const val ACTION_PAUSE_ALL = "com.vertex.dm.action.PAUSE_ALL"
    const val ACTION_RESUME_ALL = "com.vertex.dm.action.RESUME_ALL"
    const val ACTION_STOP = "com.vertex.dm.action.STOP"

    const val EXTRA_DOWNLOAD_ID = "download_id"

    /** Route the tap destination inside MainActivity. */
    const val EXTRA_ROUTE = "route"
    const val ROUTE_HOME = "home"
    const val ROUTE_DETAILS = "details"
}
