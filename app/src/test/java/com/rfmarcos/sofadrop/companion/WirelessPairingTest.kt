package com.rfmarcos.sofadrop.companion.wireless

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import java.nio.charset.StandardCharsets

class WirelessPairingTest {

    @Test
    fun pairingCodeValidationRequiresSixDigits() {
        assertTrue(PairingWebServer.isValidPairingCode("123456"))
        assertTrue(PairingWebServer.isValidPairingCode(" 004219 "))
        assertFalse(PairingWebServer.isValidPairingCode(null))
        assertFalse(PairingWebServer.isValidPairingCode(""))
        assertFalse(PairingWebServer.isValidPairingCode("12345"))
        assertFalse(PairingWebServer.isValidPairingCode("1234567"))
        assertFalse(PairingWebServer.isValidPairingCode("12ab56"))
        assertFalse(PairingWebServer.isValidPairingCode("123 456"))
    }

    @Test
    fun formParamsDecodeUrlValuesSafely() {
        val parsed = PairingWebServer.parseFormParams("code=482910&pairingPort=37123&connectPort=&note=hello%20tv+box")
        assertEquals("482910", parsed["code"])
        assertEquals("37123", parsed["pairingPort"])
        assertEquals("", parsed["connectPort"])
        assertEquals("hello tv box", parsed["note"])
        assertEquals(emptyMap<String, String>(), PairingWebServer.parseFormParams("  "))
    }

    @Test
    fun routeTokenCheckRejectsWrongOrPrefixTokens() {
        val tok = "a1b2c3d4e5f60708"
        assertTrue(PairingWebServer.routeMatchesToken("/s/$tok", tok))
        assertTrue(PairingWebServer.routeMatchesToken("/s/$tok/", tok))
        assertTrue(PairingWebServer.routeMatchesToken("/s/$tok/status", tok))
        assertTrue(PairingWebServer.routeMatchesToken("/s/$tok/pair", tok))

        assertFalse(PairingWebServer.routeMatchesToken("/", tok))
        assertFalse(PairingWebServer.routeMatchesToken("/s/wrong/status", tok))
        assertFalse(PairingWebServer.routeMatchesToken("/s/${tok}9/status", tok))
        assertFalse(PairingWebServer.routeMatchesToken(null, tok))
        assertFalse(PairingWebServer.routeMatchesToken("/s/$tok", ""))
    }

    @Test
    fun discoveryMatchesOnlyLocalTvHost() {
        assertTrue(WirelessAdbDiscovery.matchesLocalHost("127.0.0.1", "192.168.1.50"))
        assertTrue(WirelessAdbDiscovery.matchesLocalHost("::1", "192.168.1.50"))
        assertTrue(WirelessAdbDiscovery.matchesLocalHost("/192.168.1.50", "192.168.1.50"))
        assertFalse(WirelessAdbDiscovery.matchesLocalHost("192.168.1.99", "192.168.1.50"))
        assertTrue(WirelessAdbDiscovery.matchesLocalHost("192.168.1.99", null))
        assertFalse(WirelessAdbDiscovery.matchesLocalHost(null, "192.168.1.50"))
        assertFalse(WirelessAdbDiscovery.matchesLocalHost("", "192.168.1.50"))
    }

    @Test
    fun webServerServesStatusAndValidatesPairRequests() {
        var capturedCode: String? = null
        var capturedPairingPort: Int? = null
        var capturedConnectPort: Int? = null
        var capturedDirectConnectPort: Int? = null
        val token = "0123456789abcdef"

        val server = PairingWebServer(
            preferredPort = 0,
            token = token,
            statusProvider = {
                ServerStatus(
                    pairingPort = 37111,
                    connectPort = 41222,
                    busy = false,
                    done = false,
                    error = null,
                )
            },
            pairHandler = { code, pPort, cPort ->
                capturedCode = code
                capturedPairingPort = pPort
                capturedConnectPort = cPort
                PairAttemptResult(ok = true)
            },
            connectHandler = { cPort ->
                capturedDirectConnectPort = cPort
                PairAttemptResult(ok = true)
            },
        )

        val port = server.start()
        try {
            assertTrue(port > 0)

            // Invalid token returns 403
            val forbidden = request("GET", "http://127.0.0.1:$port/s/badtoken/status")
            assertEquals(403, forbidden.first)

            // Valid HTML page returns 200
            val page = request("GET", "http://127.0.0.1:$port/s/$token")
            assertEquals(200, page.first)
            assertTrue(page.second.contains("/s/$token"))

            // Status JSON returns 200 with discovered ports
            val status = request("GET", "http://127.0.0.1:$port/s/$token/status")
            assertEquals(200, status.first)
            assertEquals(
                """{"pairingPort":37111,"connectPort":41222,"busy":false,"done":false,"paired":false,"hasSavedKey":false,"error":null}""",
                status.second,
            )

            // Invalid code returns 400
            val badPair = request("POST", "http://127.0.0.1:$port/s/$token/pair", "code=123")
            assertEquals(400, badPair.first)
            assertTrue(badPair.second.contains(""""ok":false"""))

            // Valid code & ports returns 200 and passes args to handler
            val goodPair = request(
                "POST",
                "http://127.0.0.1:$port/s/$token/pair",
                "code=654321&pairingPort=38000&connectPort=42000",
            )
            assertEquals(200, goodPair.first)
            assertEquals("""{"ok":true}""", goodPair.second)
            assertEquals("654321", capturedCode)
            assertEquals(38000, capturedPairingPort)
            assertEquals(42000, capturedConnectPort)

            // Direct connect fast path enforces token and passes connectPort
            val forbiddenConnect = request("POST", "http://127.0.0.1:$port/s/badtoken/connect", "connectPort=42000")
            assertEquals(403, forbiddenConnect.first)

            val goodConnect = request("POST", "http://127.0.0.1:$port/s/$token/connect", "connectPort=43123")
            assertEquals(200, goodConnect.first)
            assertEquals("""{"ok":true}""", goodConnect.second)
            assertEquals(43123, capturedDirectConnectPort)
        } finally {
            server.stop()
        }
    }

    private fun request(method: String, urlStr: String, formBody: String? = null): Pair<Int, String> {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 3000
            readTimeout = 3000
            if (formBody != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
                outputStream.use { it.write(formBody.toByteArray(StandardCharsets.UTF_8)) }
            }
        }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val body = stream?.bufferedReader(StandardCharsets.UTF_8)?.use { it.readText() }.orEmpty()
        conn.disconnect()
        return code to body
    }

    @Test
    fun discoveryMatchesLocalHostsIpv4Ipv6AndLoopback() {
        val locals = setOf("192.168.1.138", "fe80::1d7:7771:8672:3e8f")
        assertTrue(WirelessAdbDiscovery.matchesLocalHosts(listOf("fe80::1d7:7771:8672:3e8f%wlan0"), locals))
        assertTrue(WirelessAdbDiscovery.matchesLocalHosts(listOf("/FE80::1D7:7771:8672:3E8F%16"), locals))
        assertTrue(WirelessAdbDiscovery.matchesLocalHosts(listOf("192.168.1.138"), locals))
        assertTrue(WirelessAdbDiscovery.matchesLocalHosts(listOf("::ffff:192.168.1.138"), locals))
        assertTrue(WirelessAdbDiscovery.matchesLocalHosts(listOf("127.0.0.1"), locals))
        assertTrue(WirelessAdbDiscovery.matchesLocalHosts(listOf("::1"), locals))
        assertFalse(WirelessAdbDiscovery.matchesLocalHosts(listOf("192.168.1.99", "fe80::1"), locals))
        assertFalse(WirelessAdbDiscovery.matchesLocalHosts(emptyList(), locals))
    }

    @Test
    fun parseMdnsPortsHandlesRealChromecastConnectResponsePacket() {
        val hex = "000084000001000100000004105F6164622D746C732D636F6E6E656374045F746370056C6F63616C00000C8001C00C000C00010000000A001C196164622D32353330314846444436445746542D485A487A526EC00CC039002100010000000A001200000000B19D09416E64726F69642D33C022C039001000010000000A001D1C763D4144425F5345435552455F534552564943455F56455253494F4EC067000100010000000A0004C0A8018AC067001C00010000000A0010FE8000000000000001D7777186723E8F"
        val bytes = ByteArray(hex.length / 2) { i ->
            hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        val parsed = WirelessAdbDiscovery.parseMdnsPorts(bytes)
        assertEquals(45469, parsed.connectPort)
        assertNull(parsed.pairingPort)
        assertFalse(parsed.connectLost)
        assertFalse(parsed.pairingLost)
    }

    @Test
    fun adbCnxnPacketHasExpectedHeaderAndPayload() {
        val pkt = WirelessAdbDiscovery.ADB_CNXN_PACKET
        assertEquals(31, pkt.size)
        // command 'CNXN' LE = 43 4E 58 4E
        assertEquals(0x43.toByte(), pkt[0])
        assertEquals(0x4E.toByte(), pkt[1])
        assertEquals(0x58.toByte(), pkt[2])
        assertEquals(0x4E.toByte(), pkt[3])
        // magic ~'CNXN' LE = BC B1 A7 B1
        assertEquals(0xBC.toByte(), pkt[20])
        assertEquals(0xB1.toByte(), pkt[21])
        assertEquals(0xA7.toByte(), pkt[22])
        assertEquals(0xB1.toByte(), pkt[23])
        assertEquals("host::\u0000", String(pkt, 24, 7, StandardCharsets.US_ASCII))
    }

    @Test
    fun isAdbStlsResponseAcceptsChromecastStlsAndRejectsNonAdb() {
        val validHex = "53544C5300000001000000000000000000000000ACABB3AC"
        val validBytes = ByteArray(validHex.length / 2) { i ->
            validHex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        assertTrue(WirelessAdbDiscovery.isAdbStlsResponse(validBytes))
        assertFalse(WirelessAdbDiscovery.isAdbStlsResponse(validBytes, 23))
        assertFalse(WirelessAdbDiscovery.isAdbStlsResponse(ByteArray(0)))
        assertFalse(WirelessAdbDiscovery.isAdbStlsResponse("HTTP/1.1 200 OK\r\n\r\n123456".toByteArray()))
        assertFalse(WirelessAdbDiscovery.isAdbStlsResponse(byteArrayOf(0x16, 0x03, 0x03, 0x00) + ByteArray(20)))
        val badMagic = validBytes.copyOf().apply { this[20] = 0x00 }
        assertFalse(WirelessAdbDiscovery.isAdbStlsResponse(badMagic))
    }

    @Test
    fun parseLocalPortRangeHandlesProcContentAndInvalidInputs() {
        assertEquals(32768..60999, WirelessAdbDiscovery.parseLocalPortRange("32768\t60999\n"))
        assertEquals(20000..40000, WirelessAdbDiscovery.parseLocalPortRange(" 20000   40000 "))
        assertEquals(32768..60999, WirelessAdbDiscovery.parseLocalPortRange(null))
        assertEquals(32768..60999, WirelessAdbDiscovery.parseLocalPortRange(""))
        assertEquals(32768..60999, WirelessAdbDiscovery.parseLocalPortRange("bad data"))
        assertEquals(32768..60999, WirelessAdbDiscovery.parseLocalPortRange("50000 40000"))
        assertEquals(32768..60999, WirelessAdbDiscovery.parseLocalPortRange("80 60999"))
    }

    @Test
    fun buildScanPortsPrioritizesIanaDynamicRangeWithoutDuplicates() {
        val ports = WirelessAdbDiscovery.buildScanPorts(32768..60999)
        assertEquals((30000..60999).count(), ports.size)
        val firstSliceSize = 49151 - 32768 + 1
        assertEquals(32768, ports[0])
        assertEquals(49151, ports[firstSliceSize - 1])
        val firstSlice = ports.sliceArray(0 until firstSliceSize)
        assertTrue(45469 in firstSlice)
        val unique = ports.toSet()
        assertEquals(ports.size, unique.size)
        assertTrue(unique.containsAll((30000..60999).toList()))

        val withInRangeHint = WirelessAdbDiscovery.buildScanPorts(32768..60999, hintPort = 45469)
        assertEquals(31000, withInRangeHint.size)
        assertEquals(45469, withInRangeHint[0])
        assertEquals(withInRangeHint.size, withInRangeHint.toSet().size)

        val withExternalHint = WirelessAdbDiscovery.buildScanPorts(32768..60999, hintPort = 5555)
        assertEquals(31001, withExternalHint.size)
        assertEquals(5555, withExternalHint[0])
        assertEquals(withExternalHint.size, withExternalHint.toSet().size)
    }

    @Test
    fun probeAdbTlsConnectDetectsMockStlsServerAndRejectsImmediateClose() {
        val loopback = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
        val stlsHex = "53544C5300000001000000000000000000000000ACABB3AC"
        val stlsBytes = ByteArray(stlsHex.length / 2) { i ->
            stlsHex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }

        val stlsServer = ServerSocket(0, 1, loopback)
        val receivedLen = intArrayOf(-1)
        val stlsThread = Thread {
            stlsServer.accept().use { client ->
                val buf = ByteArray(64)
                val n = client.getInputStream().read(buf)
                receivedLen[0] = n
                client.getOutputStream().apply {
                    write(stlsBytes)
                    flush()
                }
            }
        }.apply { isDaemon = true; start() }

        try {
            assertTrue(WirelessAdbDiscovery.probeAdbTlsConnect(loopback, stlsServer.localPort, 1000, 1000))
            stlsThread.join(1000)
            assertEquals(31, receivedLen[0])
        } finally {
            runCatching { stlsServer.close() }
        }

        val closeServer = ServerSocket(0, 1, loopback)
        val closeThread = Thread {
            closeServer.accept().use { /* closes immediately */ }
        }.apply { isDaemon = true; start() }

        try {
            assertFalse(WirelessAdbDiscovery.probeAdbTlsConnect(loopback, closeServer.localPort, 1000, 1000))
            closeThread.join(1000)
        } finally {
            runCatching { closeServer.close() }
        }
    }

    @Test
    fun buildPtrQuerySetsQuBitAndLabels() {
        val pkt = WirelessAdbDiscovery.buildPtrQuery("_adb-tls-connect._tcp.local", unicastResponse = true)
        assertEquals(0, pkt[4].toInt() and 0xFF)
        assertEquals(1, pkt[5].toInt() and 0xFF)
        val n = pkt.size
        // Trailer: QTYPE=12 (0x00,0x0C), QCLASS=0x8001 (QU+IN)
        assertEquals(0, pkt[n - 4].toInt() and 0xFF)
        assertEquals(12, pkt[n - 3].toInt() and 0xFF)
        assertEquals(0x80, pkt[n - 2].toInt() and 0xFF)
        assertEquals(0x01, pkt[n - 1].toInt() and 0xFF)
    }

    @Test
    fun parseMdnsPortsExtractsUncompressedCompressedAndGoodbye() {
        fun encodeName(vararg labels: String): ByteArray {
            val out = ByteArrayOutputStream()
            for (l in labels) {
                val b = l.toByteArray(StandardCharsets.UTF_8)
                out.write(b.size)
                out.write(b)
            }
            out.write(0)
            return out.toByteArray()
        }

        // 1) Uncompressed SRV packet for connect port 45469
        val p1 = ByteArrayOutputStream().apply {
            write(byteArrayOf(0, 0, 0x84.toByte(), 0, 0, 0, 0, 1, 0, 0, 0, 0))
            write(encodeName("adb-dev", "_adb-tls-connect", "_tcp", "local"))
            write(byteArrayOf(0, 33, 0, 1, 0, 0, 0, 120, 0, 8, 0, 0, 0, 0, (45469 shr 8).toByte(), (45469 and 0xFF).toByte(), 0, 0))
        }.toByteArray()
        val r1 = WirelessAdbDiscovery.parseMdnsPorts(p1)
        assertEquals(45469, r1.connectPort)
        assertNull(r1.pairingPort)
        assertFalse(r1.connectLost)

        // 2) Compressed SRV packet using 0xC0 pointer to question name for pairing port 37485
        val p2 = ByteArrayOutputStream().apply {
            // 1 question, 1 answer
            write(byteArrayOf(0, 0, 0x84.toByte(), 0, 0, 1, 0, 1, 0, 0, 0, 0))
            // Offset 12: _adb-tls-pairing._tcp.local
            write(encodeName("_adb-tls-pairing", "_tcp", "local"))
            write(byteArrayOf(0, 12, 0, 1))
            // Answer SRV owner: "adb-pair" + pointer to offset 12 (0xC0, 0x0C)
            val inst = "adb-pair".toByteArray(StandardCharsets.UTF_8)
            write(inst.size)
            write(inst)
            write(byteArrayOf(0xC0.toByte(), 12))
            write(byteArrayOf(0, 33, 0, 1, 0, 0, 0, 60, 0, 8, 0, 0, 0, 0, (37485 shr 8).toByte(), (37485 and 0xFF).toByte(), 0, 0))
        }.toByteArray()
        val r2 = WirelessAdbDiscovery.parseMdnsPorts(p2)
        assertEquals(37485, r2.pairingPort)
        assertNull(r2.connectPort)
        assertFalse(r2.pairingLost)

        // 3) TTL=0 goodbye packet marks pairingLost
        val p3 = ByteArrayOutputStream().apply {
            write(byteArrayOf(0, 0, 0x84.toByte(), 0, 0, 0, 0, 1, 0, 0, 0, 0))
            write(encodeName("adb-pair", "_adb-tls-pairing", "_tcp", "local"))
            write(byteArrayOf(0, 33, 0, 1, 0, 0, 0, 0, 0, 8, 0, 0, 0, 0, 0, 1, 0, 0))
        }.toByteArray()
        val r3 = WirelessAdbDiscovery.parseMdnsPorts(p3)
        assertTrue(r3.pairingLost)
        assertNull(r3.pairingPort)

        // 4) Cyclic pointer packet returns safely
        val cyclic = byteArrayOf(0, 0, 0x84.toByte(), 0, 0, 1, 0, 0, 0, 0, 0, 0, 0xC0.toByte(), 12, 0, 12, 0, 1)
        val r4 = WirelessAdbDiscovery.parseMdnsPorts(cyclic)
        assertNull(r4.pairingPort)
        assertNull(r4.connectPort)
    }
}
