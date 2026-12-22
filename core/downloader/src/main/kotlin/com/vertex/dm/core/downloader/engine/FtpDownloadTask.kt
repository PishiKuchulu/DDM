package com.vertex.dm.core.downloader.engine

import com.vertex.dm.core.common.errors.VertexError
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.io.RandomAccessFile
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * Lightweight zero-dependency RFC 959 FTP / RFC 4217 explicit FTPS (`AUTH TLS`)
 * downloader with `PASV`, `SIZE`, and `REST` byte-offset resume support (PROTO-02).
 */
class FtpDownloadTask(
    private val url: String,
    private val tempFile: File,
    private val alreadyDownloaded: Long,
    private val rateLimiter: RateLimiter,
    private val connectTimeoutMs: Int = 30_000,
    private val readTimeoutMs: Int = 60_000,
    private val bufferSize: Int = 64 * 1024,
) {
    data class Result(val downloadedBytes: Long, val totalBytes: Long)

    suspend fun execute(
        isCanceled: () -> Boolean,
        onTotalKnown: suspend (Long) -> Unit = {},
        onProgress: suspend (Long) -> Unit = {},
    ): Result {
        val uri = URI(url)
        val isFtps = uri.scheme.equals("ftps", ignoreCase = true)
        val host = uri.host ?: throw VertexError.InvalidUrl(url)
        val port = if (uri.port > 0) uri.port else 21
        val remotePath = uri.path?.takeIf { it.isNotBlank() } ?: throw VertexError.InvalidUrl(url)
        val userInfo = uri.userInfo
        val username = userInfo?.substringBefore(':')?.takeIf { it.isNotBlank() } ?: "anonymous"
        val password = userInfo?.substringAfter(':', "")?.takeIf { userInfo.contains(':') } ?: "vertex@local"

        var controlSocket: Socket = Socket().apply {
            connect(InetSocketAddress(host, port), connectTimeoutMs)
            soTimeout = readTimeoutMs
        }

        try {
            var reader = BufferedReader(InputStreamReader(controlSocket.getInputStream(), Charsets.UTF_8))
            var writer = BufferedWriter(OutputStreamWriter(controlSocket.getOutputStream(), Charsets.UTF_8))

            val greeting = readReply(reader)
            if (greeting.code !in 200..299) throw VertexError.ServerError(greeting.code)

            if (isFtps) {
                val authReply = sendCommand(writer, reader, "AUTH TLS")
                if (authReply.code != 234) {
                    throw VertexError.TlsError(IOException("FTPS AUTH TLS rejected: ${authReply.code}"))
                }
                val sslFactory = SSLSocketFactory.getDefault() as SSLSocketFactory
                val tlsControl = (sslFactory.createSocket(controlSocket, host, port, true) as SSLSocket).apply {
                    soTimeout = readTimeoutMs
                    startHandshake()
                }
                controlSocket = tlsControl
                reader = BufferedReader(InputStreamReader(controlSocket.getInputStream(), Charsets.UTF_8))
                writer = BufferedWriter(OutputStreamWriter(controlSocket.getOutputStream(), Charsets.UTF_8))
                sendCommand(writer, reader, "PBSZ 0")
                sendCommand(writer, reader, "PROT P")
            }

            val userReply = sendCommand(writer, reader, "USER $username")
            if (userReply.code == 331) {
                val passReply = sendCommand(writer, reader, "PASS $password")
                if (passReply.code !in 200..299) {
                    throw VertexError.PermissionDenied("FTP login failed (${passReply.code})")
                }
            } else if (userReply.code !in 200..299) {
                throw VertexError.PermissionDenied("FTP user rejected (${userReply.code})")
            }

            sendCommand(writer, reader, "TYPE I")
            val sizeReply = sendCommand(writer, reader, "SIZE $remotePath")
            val totalBytes = if (sizeReply.code == 213) {
                sizeReply.message.trim().toLongOrNull() ?: -1L
            } else {
                -1L
            }
            if (totalBytes > 0) onTotalKnown(totalBytes)

            val pasvReply = sendCommand(writer, reader, "PASV")
            if (pasvReply.code != 227) throw IOException("FTP PASV failed: ${pasvReply.code}")
            val (dataHost, dataPort) = parsePasvEndpoint(pasvReply.message, host)
                ?: throw IOException("Malformed FTP PASV response")

            var offset = alreadyDownloaded.coerceAtLeast(0L)
            if (offset > 0L) {
                val restReply = sendCommand(writer, reader, "REST $offset")
                if (restReply.code != 350) {
                    offset = 0L
                }
            }

            val rawDataSocket = Socket().apply {
                connect(InetSocketAddress(dataHost, dataPort), connectTimeoutMs)
                soTimeout = readTimeoutMs
            }
            val dataSocket: Socket = if (isFtps) {
                val sslFactory = SSLSocketFactory.getDefault() as SSLSocketFactory
                (sslFactory.createSocket(rawDataSocket, dataHost, dataPort, true) as SSLSocket).apply {
                    soTimeout = readTimeoutMs
                    startHandshake()
                }
            } else {
                rawDataSocket
            }

            dataSocket.use { ds ->
                val retrReply = sendCommand(writer, reader, "RETR $remotePath")
                if (retrReply.code !in 100..199 && retrReply.code !in 200..299) {
                    if (retrReply.code == 550) throw VertexError.LinkExpired(550)
                    throw VertexError.ServerError(retrReply.code)
                }

                tempFile.parentFile?.mkdirs()
                RandomAccessFile(tempFile, "rw").use { raf ->
                    if (raf.length() > offset) raf.setLength(offset)
                    raf.seek(offset)
                    val input = ds.getInputStream()
                    val buffer = ByteArray(bufferSize)
                    while (true) {
                        if (isCanceled()) throw VertexError.Canceled()
                        val read = input.read(buffer)
                        if (read <= 0) break
                        raf.write(buffer, 0, read)
                        offset += read
                        onProgress(offset)
                        rateLimiter.acquire(read)
                    }
                    raf.fd.sync()
                }
            }

            runCatching { readReply(reader) }
            runCatching { sendCommand(writer, reader, "QUIT") }
            val finalTotal = if (totalBytes > 0) totalBytes else offset
            return Result(downloadedBytes = offset, totalBytes = finalTotal)
        } finally {
            runCatching { controlSocket.close() }
        }
    }

    private data class Reply(val code: Int, val message: String)

    private fun sendCommand(writer: BufferedWriter, reader: BufferedReader, cmd: String): Reply {
        writer.write(cmd)
        writer.write("\r\n")
        writer.flush()
        return readReply(reader)
    }

    private fun readReply(reader: BufferedReader): Reply {
        val first = reader.readLine() ?: throw IOException("FTP connection closed")
        val code = first.take(3).toIntOrNull() ?: throw IOException("Invalid FTP reply: $first")
        val sb = StringBuilder(first.drop(4))
        if (first.length >= 4 && first[3] == '-') {
            val endPrefix = "$code "
            while (true) {
                val line = reader.readLine() ?: break
                if (line.startsWith(endPrefix)) {
                    sb.append('\n').append(line.drop(4))
                    break
                }
            }
        }
        return Reply(code, sb.toString())
    }

    companion object {
        private val PASV_REGEX = Regex("""\((\d+),(\d+),(\d+),(\d+),(\d+),(\d+)\)""")

        internal fun parsePasvEndpoint(reply: String, fallbackHost: String): Pair<String, Int>? {
            val m = PASV_REGEX.find(reply) ?: return null
            val h1 = m.groupValues[1].toIntOrNull() ?: return null
            val h2 = m.groupValues[2].toIntOrNull() ?: return null
            val h3 = m.groupValues[3].toIntOrNull() ?: return null
            val h4 = m.groupValues[4].toIntOrNull() ?: return null
            val p1 = m.groupValues[5].toIntOrNull() ?: return null
            val p2 = m.groupValues[6].toIntOrNull() ?: return null
            val port = p1 * 256 + p2
            if (port !in 1..65535) return null
            val ip = "$h1.$h2.$h3.$h4"
            // Ignore private/unspecified 0.0.0.0 returned by NATted FTP servers.
            val host = if (ip == "0.0.0.0") fallbackHost else ip
            return host to port
        }
    }
}
