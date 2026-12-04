package com.vertex.dm.core.torrent.model

import org.json.JSONArray
import org.json.JSONObject

/**
 * JSON codecs for the persisted torrent file list, file selection and manual
 * trackers. Decoding never throws: corrupt JSON yields an empty list and the
 * caller falls back to defaults (all files wanted, no extra trackers).
 */
object TorrentMetadataJson {

    fun filesToJson(files: List<TorrentFileDescriptor>): String =
        JSONArray().apply {
            files.forEach { file ->
                put(JSONObject().apply {
                    put("i", file.index)
                    put("p", file.path)
                    put("s", file.sizeBytes)
                })
            }
        }.toString()

    fun filesFromJson(json: String): List<TorrentFileDescriptor> =
        runCatching {
            JSONArray(json).let { array ->
                buildList {
                    for (i in 0 until array.length()) {
                        val obj = array.optJSONObject(i) ?: continue
                        add(
                            TorrentFileDescriptor(
                                index = obj.optInt("i", i),
                                path = obj.optString("p", ""),
                                sizeBytes = obj.optLong("s", 0L),
                            ),
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())

    fun selectionsToJson(selections: List<TorrentFileSelection>): String =
        JSONArray().apply {
            selections.forEach { selection ->
                put(JSONObject().apply {
                    put("i", selection.index)
                    put("pr", selection.priority.name)
                })
            }
        }.toString()

    fun selectionsFromJson(json: String): List<TorrentFileSelection> =
        runCatching {
            JSONArray(json).let { array ->
                buildList {
                    for (i in 0 until array.length()) {
                        val obj = array.optJSONObject(i) ?: continue
                        val priority = runCatching {
                            enumValueOf<TorrentFilePriority>(obj.optString("pr", "NORMAL"))
                        }.getOrDefault(TorrentFilePriority.NORMAL)
                        add(TorrentFileSelection(obj.optInt("i", i), priority))
                    }
                }
            }
        }.getOrDefault(emptyList())

    fun trackersToJson(trackers: List<String>): String =
        JSONArray(trackers).toString()

    fun trackersFromJson(json: String): List<String> =
        runCatching {
            JSONArray(json).let { array ->
                buildList {
                    for (i in 0 until array.length()) {
                        array.optString(i).takeIf { it.isNotBlank() }?.let { add(it) }
                    }
                }
            }
        }.getOrDefault(emptyList())
}
