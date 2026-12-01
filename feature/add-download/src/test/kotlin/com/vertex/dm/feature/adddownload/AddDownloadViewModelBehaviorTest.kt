package com.vertex.dm.feature.adddownload

import com.google.common.truth.Truth.assertThat
import com.vertex.dm.core.data.model.AddDownloadRequest
import org.junit.Test

class AddDownloadViewModelBehaviorTest {
    @Test
    fun `new download request defaults to queued not auto started`() {
        assertThat(AddDownloadRequest(url = "https://example.com/file.zip").autoStart).isFalse()
    }
}
