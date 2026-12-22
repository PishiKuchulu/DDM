package com.vertex.dm.core.data

import com.google.common.truth.Truth.assertThat
import com.vertex.dm.core.data.domain.usecase.ImportLinksUseCase
import org.junit.Test

class ImportLinksUseCaseTest {

    private val useCase = ImportLinksUseCase()

    @Test
    fun `separates valid and invalid lines including ftp`() {
        val text = """
            https://example.com/a.zip
            not a link
            http://example.com/b.mp4
            ftp://example.com/c.rar
            javascript:alert(1)
        """.trimIndent()
        val result = useCase(text)
        assertThat(result.validUrls).containsExactly(
            "https://example.com/a.zip",
            "http://example.com/b.mp4",
            "ftp://example.com/c.rar",
        ).inOrder()
        assertThat(result.invalidLines).containsExactly("not a link", "javascript:alert(1)")
            .inOrder()
    }

    @Test
    fun `expands zero-padded numeric range patterns`() {
        val result = useCase("https://example.com/part_[001-003].zip")
        assertThat(result.validUrls).containsExactly(
            "https://example.com/part_001.zip",
            "https://example.com/part_002.zip",
            "https://example.com/part_003.zip",
        ).inOrder()
    }

    @Test
    fun `parses IDM ef2 export blocks`() {
        val ef2 = """
            <
            https://example.com/one.iso
            referer: https://example.com/
            >
            <
            https://example.com/two.iso
            >
        """.trimIndent()
        val result = useCase(ef2)
        assertThat(result.validUrls).containsExactly(
            "https://example.com/one.iso",
            "https://example.com/two.iso",
        ).inOrder()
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
