package com.vertex.dm.core.storage

import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/**
 * Streaming checksum verification. Never loads files into memory — large files
 * are hashed in constant space.
 */
object FileIntegrityVerifier {

    /** Lowercase hex digest of the stream, or null when it cannot be read. */
    fun digest(algorithm: String, stream: InputStream): String? = runCatching {
        val digest = MessageDigest.getInstance(algorithm)
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = stream.read(buffer)
            if (read <= 0) break
            digest.update(buffer, 0, read)
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }.getOrNull()

    fun digestOfFile(algorithm: String, file: File): String? =
        file.inputStream().buffered().use { digest(algorithm, it) }

    /** Constant-time comparison to avoid trivial timing oracles. */
    fun matches(expected: String, actual: String?): Boolean {
        if (actual == null) return false
        val normExpected = expected.trim().lowercase()
        val normActual = actual.trim().lowercase()
        return MessageDigest.isEqual(
            normExpected.toByteArray(),
            normActual.toByteArray(),
        )
    }

    val supportedAlgorithms: List<String> = listOf("MD5", "SHA-1", "SHA-256", "SHA-512")
}
