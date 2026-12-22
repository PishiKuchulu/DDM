package com.vertex.dm.core.data.backup

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class BackupManagerCryptoTest {

    @Test
    fun `aes-256-gcm backup round trip succeeds and rejects wrong passphrase`() {
        val original = """{"schemaVersion":1,"downloads":[{"url":"https://example.com/a.zip"}]}"""
        val encrypted = BackupManager.encryptBackup(original, "correct horse battery staple")
        assertThat(encrypted).startsWith("VERTEX_BACKUP_ENC_V1:")
        assertThat(encrypted).doesNotContain("example.com")

        val decrypted = BackupManager.decryptBackup(encrypted, "correct horse battery staple")
        assertThat(decrypted).isEqualTo(original)

        val wrong = runCatching { BackupManager.decryptBackup(encrypted, "wrong-passphrase") }
        assertThat(wrong.isFailure).isTrue()
    }
}
