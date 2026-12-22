package com.vertex.dm.core.common.domain

import com.vertex.dm.core.common.DownloadStatus
import com.vertex.dm.core.common.NetworkPolicy
import com.vertex.dm.core.common.NetworkStatus
import com.vertex.dm.core.common.NetworkType
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class NetworkPolicyEvaluatorTest {

    private val wifi = NetworkStatus(
        type = NetworkType.WIFI,
        isMetered = false,
        isRoaming = false,
        isInternetValidated = true,
    )

    private val cellular = NetworkStatus(
        type = NetworkType.CELLULAR,
        isMetered = true,
        isRoaming = false,
        isInternetValidated = true,
    )

    private val roaming = cellular.copy(isRoaming = true)

    private val offline = NetworkStatus.OFFLINE

    @Test
    fun `offline always blocks`() {
        val decision = NetworkPolicyEvaluator.evaluate(NetworkPolicy.ANY, false, offline)
        assertThat(decision).isEqualTo(
            NetworkPolicyEvaluator.Decision.Blocked(DownloadStatus.WAITING_FOR_NETWORK),
        )
    }

    @Test
    fun `any policy allows cellular`() {
        val decision = NetworkPolicyEvaluator.evaluate(NetworkPolicy.ANY, false, cellular)
        assertThat(decision).isEqualTo(NetworkPolicyEvaluator.Decision.Allowed)
    }

    @Test
    fun `unmetered only blocks cellular`() {
        val decision = NetworkPolicyEvaluator.evaluate(NetworkPolicy.UNMETERED_ONLY, false, cellular)
        assertThat(decision).isEqualTo(
            NetworkPolicyEvaluator.Decision.Blocked(DownloadStatus.WAITING_FOR_WIFI),
        )
    }

    @Test
    fun `unmetered only allows wifi`() {
        val decision = NetworkPolicyEvaluator.evaluate(NetworkPolicy.UNMETERED_ONLY, false, wifi)
        assertThat(decision).isEqualTo(NetworkPolicyEvaluator.Decision.Allowed)
    }

    @Test
    fun `per-download unmetered flag blocks cellular even with any policy`() {
        val decision = NetworkPolicyEvaluator.evaluate(NetworkPolicy.ANY, true, cellular)
        assertThat(decision).isEqualTo(
            NetworkPolicyEvaluator.Decision.Blocked(DownloadStatus.WAITING_FOR_WIFI),
        )
    }

    @Test
    fun `roaming blocked only for except-roaming policy`() {
        val blocked = NetworkPolicyEvaluator.evaluate(
            NetworkPolicy.ANY_EXCEPT_ROAMING, false, roaming,
        )
        assertThat(blocked).isEqualTo(
            NetworkPolicyEvaluator.Decision.Blocked(DownloadStatus.WAITING_FOR_NETWORK),
        )
        val allowed = NetworkPolicyEvaluator.evaluate(NetworkPolicy.ANY, false, roaming)
        assertThat(allowed).isEqualTo(NetworkPolicyEvaluator.Decision.Allowed)
    }

    @Test
    fun `unvalidated network counts as offline`() {
        val flaky = wifi.copy(isInternetValidated = false)
        val decision = NetworkPolicyEvaluator.evaluate(NetworkPolicy.ANY, false, flaky)
        assertThat(decision).isEqualTo(
            NetworkPolicyEvaluator.Decision.Blocked(DownloadStatus.WAITING_FOR_NETWORK),
        )
    }

    @Test
    fun `unmetered only blocks metered vpn and allows unmetered vpn`() {
        val meteredVpn = NetworkStatus(
            type = NetworkType.VPN,
            isMetered = true,
            isRoaming = false,
            isInternetValidated = true,
        )
        val unmeteredVpn = meteredVpn.copy(isMetered = false)
        assertThat(
            NetworkPolicyEvaluator.evaluate(NetworkPolicy.UNMETERED_ONLY, false, meteredVpn),
        ).isEqualTo(NetworkPolicyEvaluator.Decision.Blocked(DownloadStatus.WAITING_FOR_WIFI))
        assertThat(
            NetworkPolicyEvaluator.evaluate(NetworkPolicy.UNMETERED_ONLY, false, unmeteredVpn),
        ).isEqualTo(NetworkPolicyEvaluator.Decision.Allowed)
    }

    @Test
    fun `cellular only allows cellular and blocks wifi`() {
        assertThat(NetworkPolicyEvaluator.evaluate(NetworkPolicy.CELLULAR_ONLY, false, cellular))
            .isEqualTo(NetworkPolicyEvaluator.Decision.Allowed)
        assertThat(NetworkPolicyEvaluator.evaluate(NetworkPolicy.CELLULAR_ONLY, false, wifi))
            .isEqualTo(NetworkPolicyEvaluator.Decision.Blocked(DownloadStatus.WAITING_FOR_NETWORK))
    }

    @Test
    fun `data saver pauses metered connections when honored`() {
        val dataSaverCellular = cellular.copy(isDataSaverActive = true)
        assertThat(
            NetworkPolicyEvaluator.evaluate(NetworkPolicy.ANY, false, dataSaverCellular, honorDataSaver = true),
        ).isEqualTo(NetworkPolicyEvaluator.Decision.Blocked(DownloadStatus.WAITING_FOR_WIFI))
        assertThat(
            NetworkPolicyEvaluator.evaluate(NetworkPolicy.ANY, false, dataSaverCellular, honorDataSaver = false),
        ).isEqualTo(NetworkPolicyEvaluator.Decision.Allowed)
    }
}
