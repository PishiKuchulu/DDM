package com.vertex.dm.core.data

import com.vertex.dm.core.data.domain.usecase.ImportLinksUseCase
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class ImportLinksUseCaseTest {

    private val useCase = ImportLinksUseCase()

    @Test
    fun `separates valid and invalid lines`() {
        val text = """
            https://example.com/a.zip
            not a link
            http://example.com/b.mp4
            ftp://example.com/c.rar
        """.trimIndent()
        val result = useCase(text)
        assertThat(result.validUrls).containsExactly(
            "https://example.com/a.zip",
            "http://example.com/b.mp4",
        ).inOrder()
        assertThat(result.invalidLines).containsExactly("not a link", "ftp://example.com/c.rar")
            .inOrder()
    }

    @Test
    fun `dedupes repeated urls`() {
        val result = useCase(
            """
            https://example.com/x.zip
            https://example.com/x.zip
            """.trimIndent(),
        )
        assertThat(result.validUrls).hasSize(1)
    }

    @Test
    fun `parses bytes from imported txt file`() {
        val bytes = "https://example.com/file.iso\nbroken".toByteArray()
        val result = useCase(bytes)
        assertThat(result.validUrls).containsExactly("https://example.com/file.iso")
        assertThat(result.invalidLines).containsExactly("broken")
    }

    @Test
    fun `empty input yields empty result`() {
        val result = useCase("")
        assertThat(result.validUrls).isEmpty()
        assertThat(result.invalidLines).isEmpty()
    }
}
