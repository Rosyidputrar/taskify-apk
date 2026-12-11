package com.rosyidputrar.taskify.core.data.vps

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class VpsApiHostTest {

    private fun parse(raw: String) = Json.parseToJsonElement(raw).jsonObject.toApiHost()

    @Test
    fun `host baru tanpa ssh dan belum pernah lapor tetap terbaca`() {
        // Bentuk persis balasan `vps-hosts` action=create untuk host tanpa SSH.
        val host = parse(
            """
            {"id":"h1","name":"tes","intervalS":30,
             "alerts":{"cpuPct":90,"memPct":90,"diskPct":90,"offlineS":300},
             "ssh":null,"lastSeenAt":null,"createdAt":"2026-12-11T00:00:00+00:00","deletedAt":null}
            """,
        )
        assertNotNull(host)
        assertEquals("tes", host!!.name)
        assertEquals(30, host.intervalS)
        assertNull(host.ssh)
        assertNull(host.lastSeenAt)
    }

    @Test
    fun `host dengan ssh terbaca`() {
        val host = parse(
            """
            {"id":"h2","name":"vps","intervalS":60,"alerts":{"cpuPct":80,"memPct":85,"diskPct":95,"offlineS":120},
             "ssh":{"host":"1.2.3.4","port":2222,"user":"root","hostKey":null},
             "lastSeenAt":"2026-12-11T00:00:00+00:00"}
            """,
        )
        assertEquals("1.2.3.4", host!!.ssh!!.host)
        assertEquals(2222, host.ssh!!.port)
        assertEquals(80, host.alerts.cpuPct)
        assertNotNull(host.lastSeenAt)
    }
}

class VpsCacheDiskTest {
    @Test
    fun `rincian disk bertahan setelah ditulis dan dibaca dari cache`() {
        val payload = Json.parseToJsonElement(
            """{"disk":[{"mount":"/","used":27461754880,"total":63290032128}]}""",
        ).jsonObject
        val host = HostDto(id = "h", name = "tes", lastPayload = payload).toDomain()
        assertEquals(1, host.disks.size)
        val back = host.toDto().toDomain()
        assertEquals(host.disks, back.disks)
    }
}
