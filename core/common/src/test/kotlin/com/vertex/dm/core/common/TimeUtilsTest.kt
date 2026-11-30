package com.vertex.dm.core.common

import com.vertex.dm.core.common.util.TimeUtils
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TimeUtilsTest {

    @Test
    fun `formats byte sizes`() {
        assertThat(TimeUtils.formatBytes(500)).isEqualTo("500 B")
        assertThat(TimeUtils.formatBytes(1024)).isEqualTo("1.0 KB")
        assertThat(TimeUtils.formatBytes(1536)).isEqualTo("1.5 KB")
        assertThat(TimeUtils.formatBytes((1.5 * 1024 * 1024).toLong())).isEqualTo("1.5 MB")
        assertThat(TimeUtils.formatBytes(3L * 1024 * 1024 * 1024)).isEqualTo("3.0 GB")
    }

    @Test
    fun `negative size means unknown`() {
        assertThat(TimeUtils.formatBytes(-1)).isEqualTo("—")
    }

    @Test
    fun `formats speed`() {
        assertThat(TimeUtils.formatSpeed(2048)).isEqualTo("2.0 KB/s")
        assertThat(TimeUtils.formatSpeed(0)).isEqualTo("0 B/s")
    }

    @Test
    fun `formats eta`() {
        assertThat(TimeUtils.formatEta(45)).isEqualTo("45s")
        assertThat(TimeUtils.formatEta(750)).isEqualTo("12m 30s")
        assertThat(TimeUtils.formatEta(3900)).isEqualTo("1h 05m")
    }

    @Test
    fun `formats duration with hours`() {
        assertThat(TimeUtils.formatDuration(((3 * 3600) + (5 * 60) + 12) * 1000L))
            .isEqualTo("3h 05m 12s")
    }
}
