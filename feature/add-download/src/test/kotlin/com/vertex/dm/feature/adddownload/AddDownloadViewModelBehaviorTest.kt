package com.vertex.dm.feature.adddownload

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class AddDownloadViewModelBehaviorTest {
    @Test
    fun `new download UI defaults to queued not auto started`() {
        assertThat(AddDownloadUiState().autoStart).isFalse()
    }
}
