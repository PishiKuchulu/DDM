package com.vertex.dm.feature.adddownload

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class AddDownloadViewModelBehaviorTest {
    @Test
    fun `new download UI defaults are safe and aligned with engine defaults`() {
        val state = AddDownloadUiState()
        assertThat(state.connections).isEqualTo(8)
        assertThat(state.selectedQueueId).isEqualTo(1L)
        assertThat(state.canAddSingle).isFalse()
        assertThat(state.fat32Warning).isFalse()
    }
}
