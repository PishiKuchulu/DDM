package com.vertex.dm.core.common

import com.google.common.truth.Truth.assertThat
import com.vertex.dm.core.common.util.SecretRedactor
import org.junit.Test

class SecretRedactorTest {

    @Test
    fun `redacts userinfo and sensitive query params in urls`() {
        val raw = "https://alice:s3cr3t@cdn.example.com/file.bin?token=abc123&sig=xyz&page=2"
        val redacted = SecretRedactor.redactUrl(raw)
        assertThat(redacted).doesNotContain("s3cr3t")
        assertThat(redacted).doesNotContain("abc123")
        assertThat(redacted).doesNotContain("xyz")
        assertThat(redacted).contains("page=2")
    }

    @Test
    fun `redacts authorization and cookie headers in log text`() {
        val raw = "Failed Authorization: Bearer eyJhbGciOiJIUzI1NiJ9 Cookie: session=secret123"
        val redacted = SecretRedactor.redactText(raw)
        assertThat(redacted).doesNotContain("eyJhbGciOiJIUzI1NiJ9")
        assertThat(redacted).doesNotContain("secret123")
    }
}
