package com.vertex.dm.core.downloader

import com.google.common.truth.Truth.assertThat
import com.vertex.dm.core.downloader.engine.FtpDownloadTask
import org.junit.Test

class FtpDownloadTaskTest {

    @Test
    fun `parses PASV endpoint host and port`() {
        val endpoint = FtpDownloadTask.parsePasvEndpoint("227 Entering Passive Mode (192,0,2,10,195,80).", "ftp.example.com")
        assertThat(endpoint).isEqualTo("192.0.2.10" to (195 * 256 + 80))
    }

    @Test
    fun `returns null on malformed PASV response`() {
        assertThat(FtpDownloadTask.parsePasvEndpoint("500 Syntax error", "ftp.example.com")).isNull()
    }
}
