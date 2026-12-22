package com.vertex.dm.core.network

import com.google.common.truth.Truth.assertThat
import com.vertex.dm.core.network.dns.DohDns
import org.junit.Test

class DohDnsTest {

    @Test
    fun `parses valid A and AAAA json answers`() {
        val json = """
            {"Status":0,"Answer":[
              {"name":"example.com.","type":1,"TTL":300,"data":"93.184.216.34"},
              {"name":"example.com.","type":28,"TTL":300,"data":"2606:2800:220:1:248:1893:25c8:1946"},
              {"name":"example.com.","type":5,"TTL":300,"data":"alias.example.com."}
            ]}
        """.trimIndent()
        val addrs = DohDns.parseAnswers(json)
        assertThat(addrs.map { it.hostAddress }).containsExactly(
            "93.184.216.34",
            "2606:2800:220:1:248:1893:25c8:1946",
        )
    }

    @Test
    fun `returns empty list on malformed json`() {
        assertThat(DohDns.parseAnswers("not-json")).isEmpty()
    }
}
