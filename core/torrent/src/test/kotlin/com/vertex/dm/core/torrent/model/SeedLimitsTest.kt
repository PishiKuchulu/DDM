package com.vertex.dm.core.torrent.model

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SeedLimitsTest {

    @Test fun `unlimited never stops`() {
        assertThat(
            SeedLimits.shouldStop(
                uploadedPayloadBytes = 10_000_000L,
                downloadedPayloadBytes = 1_000_000L,
                seedingDurationSeconds = 100_000L,
                ratioLimit = 0f,
                timeLimitMinutes = 0L,
            ),
        ).isFalse()
    }

    @Test fun `ratio limit stops at exactly the ratio`() {
        assertThat(
            SeedLimits.shouldStop(
                uploadedPayloadBytes = 2_000L,
                downloadedPayloadBytes = 1_000L,
                seedingDurationSeconds = 10L,
                ratioLimit = 2f,
                timeLimitMinutes = 0L,
            ),
        ).isTrue()
    }

    @Test fun `ratio below the limit keeps seeding`() {
        assertThat(
            SeedLimits.shouldStop(
                uploadedPayloadBytes = 1_500L,
                downloadedPayloadBytes = 1_000L,
                seedingDurationSeconds = 10L,
                ratioLimit = 2f,
                timeLimitMinutes = 0L,
            ),
        ).isFalse()
    }

    @Test fun `ratio is not evaluated before anything is downloaded`() {
        assertThat(
            SeedLimits.shouldStop(
                uploadedPayloadBytes = 5_000L,
                downloadedPayloadBytes = 0L,
                seedingDurationSeconds = 10L,
                ratioLimit = 1f,
                timeLimitMinutes = 0L,
            ),
        ).isFalse()
    }

    @Test fun `time limit stops at the boundary`() {
        assertThat(
            SeedLimits.shouldStop(
                uploadedPayloadBytes = 0L,
                downloadedPayloadBytes = 1_000L,
                seedingDurationSeconds = 3_600L,
                ratioLimit = 0f,
                timeLimitMinutes = 60L,
            ),
        ).isTrue()
    }

    @Test fun `time below the limit keeps seeding`() {
        assertThat(
            SeedLimits.shouldStop(
                uploadedPayloadBytes = 0L,
                downloadedPayloadBytes = 1_000L,
                seedingDurationSeconds = 3_599L,
                ratioLimit = 0f,
                timeLimitMinutes = 60L,
            ),
        ).isFalse()
    }

    @Test fun `ratio reports null until download starts`() {
        assertThat(SeedLimits.ratio(100L, 0L)).isNull()
        assertThat(SeedLimits.ratio(200L, 100L)).isEqualTo(2.0)
    }

    // AUD-563: ratio against total torrent size (pure-seed denominator).

    @Test fun `ratioAgainstTotal pure seed divides uploaded by total`() {
        assertThat(SeedLimits.ratioAgainstTotal(100L, 50L)).isEqualTo(2.0)
        assertThat(SeedLimits.ratioAgainstTotal(25L, 100L)).isEqualTo(0.25)
    }

    @Test fun `ratioAgainstTotal zero total is null`() {
        assertThat(SeedLimits.ratioAgainstTotal(100L, 0L)).isNull()
        assertThat(SeedLimits.ratioAgainstTotal(0L, 0L)).isNull()
    }

    @Test fun `shouldStopForTotal fires on ratio for a pure seed`() {
        assertThat(
            SeedLimits.shouldStopForTotal(
                uploadedPayloadBytes = 100L,
                totalSizeBytes = 50L,
                seedingDurationSeconds = 10L,
                ratioLimit = 2f,
                timeLimitMinutes = 0L,
            ),
        ).isTrue()
        assertThat(
            SeedLimits.shouldStopForTotal(
                uploadedPayloadBytes = 99L,
                totalSizeBytes = 50L,
                seedingDurationSeconds = 10L,
                ratioLimit = 2f,
                timeLimitMinutes = 0L,
            ),
        ).isFalse()
    }

    @Test fun `shouldStopForTotal fires on time limit`() {
        assertThat(
            SeedLimits.shouldStopForTotal(
                uploadedPayloadBytes = 0L,
                totalSizeBytes = 50L,
                seedingDurationSeconds = 3_600L,
                ratioLimit = 0f,
                timeLimitMinutes = 60L,
            ),
        ).isTrue()
        assertThat(
            SeedLimits.shouldStopForTotal(
                uploadedPayloadBytes = 0L,
                totalSizeBytes = 50L,
                seedingDurationSeconds = 3_599L,
                ratioLimit = 0f,
                timeLimitMinutes = 60L,
            ),
        ).isFalse()
    }

    @Test fun `shouldStopForTotal with zero total never fires on ratio`() {
        assertThat(
            SeedLimits.shouldStopForTotal(
                uploadedPayloadBytes = 10_000L,
                totalSizeBytes = 0L,
                seedingDurationSeconds = 10L,
                ratioLimit = 1f,
                timeLimitMinutes = 0L,
            ),
        ).isFalse()
    }
}
