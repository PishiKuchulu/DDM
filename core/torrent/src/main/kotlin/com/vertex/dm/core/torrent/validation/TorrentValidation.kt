package com.vertex.dm.core.torrent.validation

import com.vertex.dm.core.torrent.model.MagnetDescriptor
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.URI
import java.util.Locale

object TorrentValidation {
    const val MAX_TORRENT_FILE_BYTES: Int = 16 * 1024 * 1024
    const val MAX_FILES: Int = 100_000
    const val MAX_MAGNET_LENGTH: Int = 16 * 1024

    private val hex40 = Regex("^[0-9a-fA-F]{40}$")
    private val base32 = Regex("^[A-Z2-7]{32}$")
    private val hex64 = Regex("^[0-9a-fA-F]{64}$")

    fun validateTorrentSize(size: Int): Result<Unit> =
        if (size in 1..MAX_TORRENT_FILE_BYTES) Result.success(Unit)
        else Result.failure(IllegalArgumentException("Torrent metadata exceeds the 16 MiB safety limit"))

    /** Reads at most [maxBytes] bytes from [input], failing before allocating unbounded memory. */
    fun readBounded(input: InputStream, maxBytes: Int = MAX_TORRENT_FILE_BYTES): ByteArray {
        require(maxBytes in 1..MAX_TORRENT_FILE_BYTES) { "Invalid torrent byte limit" }
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read == -1) break
            total += read
            if (total > maxBytes.toLong()) {
                throw IllegalArgumentException("Torrent metadata exceeds the 16 MiB safety limit")
            }
            out.write(buffer, 0, read)
        }
        val data = out.toByteArray()
        validateTorrentSize(data.size).getOrThrow()
        return data
    }

    fun validateFileCount(count: Int): Result<Unit> =
        if (count in 1..MAX_FILES) Result.success(Unit)
        else Result.failure(IllegalArgumentException("Torrent contains an unsupported number of files"))

    fun parseMagnet(raw: String): Result<MagnetDescriptor> = runCatching {
        require(raw.length in 1..MAX_MAGNET_LENGTH) { "Magnet URI is too large" }
        val uri = URI(raw.trim())
        require(uri.scheme.equals("magnet", ignoreCase = true)) { "Unsupported URI scheme" }
        val query = parseQuery(uri.rawSchemeSpecificPart?.removePrefix("?").orEmpty())
        val xtValues = query["xt"].orEmpty()
        val v1 = xtValues.asSequence()
            .mapNotNull(::parseBtih)
            .firstOrNull()
        val v2 = xtValues.asSequence()
            .mapNotNull(::parseBtmh)
            .firstOrNull()
        require(v1 != null || v2 != null) { "Magnet URI has no supported BitTorrent info-hash" }
        MagnetDescriptor(
            originalUri = raw.trim(),
            displayName = query["dn"]?.firstOrNull()?.takeIf { it.isNotBlank() },
            infoHashV1 = v1,
            infoHashV2 = v2,
            trackers = query["tr"].orEmpty().filter { it.isNotBlank() }.distinct(),
        )
    }

    fun validateTorrentPath(path: String): Result<Unit> = runCatching {
        require(path.isNotBlank()) { "Torrent path is empty" }
        require(!path.startsWith('/')) { "Absolute torrent paths are not allowed" }
        require(!path.startsWith('\\')) { "Absolute torrent paths are not allowed" }
        require(!Regex("^[A-Za-z]:[\\\\/]").containsMatchIn(path)) { "Drive-qualified torrent paths are not allowed" }
        val normalized = path.replace('\\', '/')
        val parts = normalized.split('/')
        require(parts.none { it == ".." }) { "Parent traversal is not allowed" }
        require(parts.none { it.isEmpty() && normalized.isNotEmpty() }) { "Empty torrent path segment is not allowed" }
    }

    private fun parseBtih(value: String): String? {
        val payload = value.replace(Regex("(?i)^urn:btih:"), "").trim()
        return when {
            hex40.matches(payload) -> payload.lowercase(Locale.ROOT)
            base32.matches(payload.uppercase(Locale.ROOT)) -> Base32.decode(payload.uppercase(Locale.ROOT))
                ?.joinToString("") { "%02x".format(it.toInt() and 0xff) }
            else -> null
        }
    }

    /** Supports the common v2 multihash form: urn:btmh:1220<64 hex SHA-256>. */
    private fun parseBtmh(value: String): String? {
        val payload = value.replace(Regex("(?i)^urn:btmh:"), "")
        return if (payload.length == 68 && payload.startsWith("1220", ignoreCase = true) && hex64.matches(payload.substring(4))) {
            payload.substring(4).lowercase(Locale.ROOT)
        } else null
    }

    private fun parseQuery(raw: String): Map<String, List<String>> {
        if (raw.isEmpty()) return emptyMap()
        return raw.split('&').mapNotNull { pair ->
            val pieces = pair.split('=', limit = 2)
            val key = percentDecode(pieces[0]).lowercase(Locale.ROOT)
            if (key.isBlank()) null else key to percentDecode(pieces.getOrElse(1) { "" })
        }.groupBy({ it.first }, { it.second })
    }

    private fun percentDecode(value: String): String = java.net.URLDecoder.decode(value, Charsets.UTF_8.name())

    private object Base32 {
        private const val ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
        fun decode(input: String): ByteArray? {
            if (input.length != 32 || input.any { it !in ALPHABET }) return null
            val out = ByteArray(20)
            var buffer = 0
            var bits = 0
            var index = 0
            for (c in input) {
                buffer = (buffer shl 5) or ALPHABET.indexOf(c)
                bits += 5
                if (bits >= 8) {
                    bits -= 8
                    if (index >= out.size) return null
                    out[index++] = ((buffer shr bits) and 0xff).toByte()
                }
            }
            return if (index == 20) out else null
        }
    }
}
