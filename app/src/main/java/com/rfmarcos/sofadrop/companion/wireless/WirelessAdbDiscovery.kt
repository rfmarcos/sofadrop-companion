package com.rfmarcos.sofadrop.companion.wireless

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.util.Log
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.StandardSocketOptions
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class WirelessAdbDiscovery(
    context: Context,
    private val localIp: String?,
    private val hintPort: Int? = null,
    private val onChanged: (pairingPort: Int?, connectPort: Int?) -> Unit,
) {
    private val appContext = context.applicationContext
    private val nsd = appContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val lock = Any()
    private val stateLock = Any()

    private var resolveExecutor: ExecutorService? = null
    private var pairingListener: NsdManager.DiscoveryListener? = null
    private var connectListener: NsdManager.DiscoveryListener? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    private var mcSocket: MulticastSocket? = null
    private var quSocket: MulticastSocket? = null
    private var mcThread: Thread? = null
    private var quThread: Thread? = null
    private var probeThread: Thread? = null
    private val registeredInfoCallbacks = mutableMapOf<Pair<Boolean, String>, Any>()

    @Volatile private var running = false
    @Volatile private var localIps: Set<String> = emptySet()
    @Volatile private var lastNoSrvLogMs = 0L

    @Volatile var pairingPort: Int? = null
        private set

    @Volatile var connectPort: Int? = null
        private set

    private var pairingServiceName: String? = null
    private var connectServiceName: String? = null
    private var pairingFromUdp = false
    private var lastPairingUdpMs = 0L

    fun start() {
        synchronized(lock) {
            if (running) return
            running = true
            localIps = collectLocalIps(localIp)
            Log.i(TAG, "mDNS discovery start: localIp=$localIp localIps=$localIps")

            multicastLock = runCatching {
                wifiManager?.createMulticastLock("SofadropCompanionMdns")?.apply {
                    setReferenceCounted(false)
                    acquire()
                }
            }.onFailure {
                Log.w(TAG, "MulticastLock acquire failed", it)
            }.getOrNull()

            resolveExecutor = Executors.newSingleThreadExecutor { r ->
                Thread(r, "SofadropNsdResolve").apply { isDaemon = true }
            }

            nsd?.let { manager ->
                val pListener = createListener(isPairing = true)
                val cListener = createListener(isPairing = false)
                pairingListener = pListener
                connectListener = cListener
                runCatching { manager.discoverServices(PAIRING_SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, pListener) }
                    .onFailure { Log.w(TAG, "Pairing mDNS start failed", it) }
                runCatching { manager.discoverServices(CONNECT_SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, cListener) }
                    .onFailure { Log.w(TAG, "Connect mDNS start failed", it) }
            }

            mcThread = Thread({ runMulticastLoop() }, "SofadropMdnsMc5353").apply {
                isDaemon = true
                start()
            }
            quThread = Thread({ runUnicastQueryLoop() }, "SofadropMdnsQu").apply {
                isDaemon = true
                start()
            }
            probeThread = Thread({ runLocalConnectProbeLoop() }, "SofadropAdbLocalProbe").apply {
                isDaemon = true
                start()
            }
        }
    }

    fun stop() {
        synchronized(lock) {
            if (!running) return
            running = false

            if (Build.VERSION.SDK_INT >= 34) {
                val manager = nsd
                registeredInfoCallbacks.values.forEach { cb ->
                    runCatching {
                        manager?.unregisterServiceInfoCallback(cb as NsdManager.ServiceInfoCallback)
                    }
                }
            }
            registeredInfoCallbacks.clear()

            pairingListener?.let { l -> runCatching { nsd?.stopServiceDiscovery(l) } }
            connectListener?.let { l -> runCatching { nsd?.stopServiceDiscovery(l) } }
            pairingListener = null
            connectListener = null

            runCatching { mcSocket?.close() }
            mcSocket = null
            mcThread?.interrupt()
            mcThread = null

            runCatching { quSocket?.close() }
            quSocket = null
            quThread?.interrupt()
            quThread = null

            probeThread?.interrupt()
            probeThread = null

            resolveExecutor?.shutdownNow()
            resolveExecutor = null

            runCatching {
                if (multicastLock?.isHeld == true) multicastLock?.release()
            }
            multicastLock = null
        }
    }

    private fun createListener(isPairing: Boolean) = object : NsdManager.DiscoveryListener {
        override fun onStartDiscoveryFailed(serviceType: String?, errorCode: Int) {
            Log.w(TAG, "mDNS start failed for $serviceType: $errorCode")
        }

        override fun onStopDiscoveryFailed(serviceType: String?, errorCode: Int) {
            Log.w(TAG, "mDNS stop failed for $serviceType: $errorCode")
        }

        override fun onDiscoveryStarted(serviceType: String?) {}
        override fun onDiscoveryStopped(serviceType: String?) {}

        override fun onServiceFound(serviceInfo: NsdServiceInfo) {
            Log.d(TAG, "mDNS NSD onServiceFound isPairing=$isPairing name=${serviceInfo.serviceName}")
            enqueueResolve(serviceInfo, isPairing)
        }

        override fun onServiceLost(serviceInfo: NsdServiceInfo) {
            val name = serviceInfo.serviceName
            var changed = false
            synchronized(stateLock) {
                if (isPairing && name == pairingServiceName) {
                    pairingPort = null
                    pairingServiceName = null
                    pairingFromUdp = false
                    changed = true
                } else if (!isPairing && name == connectServiceName) {
                    connectPort = null
                    connectServiceName = null
                    changed = true
                }
            }
            if (changed) notifyState()
        }
    }

    private fun enqueueResolve(serviceInfo: NsdServiceInfo, isPairing: Boolean) {
        if (Build.VERSION.SDK_INT >= 34) {
            registerApi34Callback(serviceInfo, isPairing)
            return
        }
        resolveLegacy(serviceInfo, isPairing)
    }

    private fun registerApi34Callback(serviceInfo: NsdServiceInfo, isPairing: Boolean) {
        if (Build.VERSION.SDK_INT < 34) return
        val manager = nsd ?: return
        val key = isPairing to serviceInfo.serviceName
        val exec: ExecutorService
        synchronized(lock) {
            if (!running) return
            val existingExec = resolveExecutor ?: return
            if (existingExec.isShutdown) return
            if (key in registeredInfoCallbacks) return
            exec = existingExec

            val cb = object : NsdManager.ServiceInfoCallback {
                override fun onServiceInfoCallbackRegistrationFailed(errorCode: Int) {
                    Log.d(TAG, "NSD ServiceInfoCallback reg failed (${serviceInfo.serviceName}): $errorCode")
                }

                override fun onServiceInfoCallbackUnregistered() {}

                override fun onServiceUpdated(resolved: NsdServiceInfo) {
                    @Suppress("DEPRECATION")
                    val hosts = buildList {
                        resolved.hostAddresses.mapNotNullTo(this) { it.hostAddress }
                        resolved.host?.hostAddress?.let { add(it) }
                    }
                    val port = resolved.port
                    if (matchesLocalHosts(hosts, localIps) && port in 1..65535) {
                        Log.i(TAG, "mDNS NSD discovered ${if (isPairing) "pairing" else "connect"} port=$port hosts=$hosts")
                        applyResolvedPort(
                            isPairing = isPairing,
                            port = port,
                            serviceName = resolved.serviceName,
                            fromUdp = false,
                        )
                    }
                }

                override fun onServiceLost() {
                    var changed = false
                    synchronized(stateLock) {
                        if (isPairing && serviceInfo.serviceName == pairingServiceName) {
                            pairingPort = null
                            pairingServiceName = null
                            pairingFromUdp = false
                            changed = true
                        } else if (!isPairing && serviceInfo.serviceName == connectServiceName) {
                            connectPort = null
                            connectServiceName = null
                            changed = true
                        }
                    }
                    if (changed) notifyState()
                }
            }
            registeredInfoCallbacks[key] = cb
            runCatching { manager.registerServiceInfoCallback(serviceInfo, exec, cb) }
                .onFailure {
                    registeredInfoCallbacks.remove(key)
                    Log.w(TAG, "registerServiceInfoCallback failed", it)
                }
        }
    }

    @Suppress("DEPRECATION")
    private fun resolveLegacy(serviceInfo: NsdServiceInfo, isPairing: Boolean) {
        val exec = synchronized(lock) { resolveExecutor } ?: return
        if (!running || exec.isShutdown) return
        runCatching {
            exec.submit {
                val manager = nsd ?: return@submit
                if (!running) return@submit
                val latch = CountDownLatch(1)
                val listener = object : NsdManager.ResolveListener {
                    override fun onResolveFailed(info: NsdServiceInfo?, errorCode: Int) {
                        Log.d(TAG, "mDNS resolve failed (${info?.serviceName}): $errorCode")
                        latch.countDown()
                    }

                    override fun onServiceResolved(resolved: NsdServiceInfo) {
                        val hosts = listOfNotNull(resolved.host?.hostAddress)
                        val port = resolved.port
                        if (matchesLocalHosts(hosts, localIps) && port in 1..65535) {
                            Log.i(TAG, "mDNS legacy discovered ${if (isPairing) "pairing" else "connect"} port=$port")
                            applyResolvedPort(
                                isPairing = isPairing,
                                port = port,
                                serviceName = resolved.serviceName,
                                fromUdp = false,
                            )
                        }
                        latch.countDown()
                    }
                }
                runCatching {
                    manager.resolveService(serviceInfo, listener)
                    latch.await(3, TimeUnit.SECONDS)
                }
            }
        }
    }

    private fun runMulticastLoop() {
        var socket: MulticastSocket? = null
        try {
            val iface = findMulticastInterface(localIp)
            socket = runCatching {
                MulticastSocket(null).apply {
                    reuseAddress = true
                    bind(InetSocketAddress(MDNS_PORT))
                }
            }.getOrElse {
                MulticastSocket(MDNS_PORT)
            }.apply {
                soTimeout = UDP_SO_TIMEOUT_MS
                timeToLive = 255
                @Suppress("DEPRECATION")
                runCatching { loopbackMode = false }
                runCatching { setOption(StandardSocketOptions.IP_MULTICAST_LOOP, true) }
                iface?.let { runCatching { networkInterface = it } }
            }

            val v4Group = InetAddress.getByName(MDNS_MULTICAST_ADDR)
            val joinedV4 = joinMulticastGroup(socket, v4Group, iface)
            val v6Group = runCatching { InetAddress.getByName(MDNS_MULTICAST_V6_ADDR) }.getOrNull()
                ?.takeIf { joinMulticastGroup(socket, it, iface) }

            Log.d(TAG, "mDNS MC5353 started iface=${iface?.name} v4Joined=$joinedV4 v6Joined=${v6Group != null}")

            synchronized(lock) {
                if (!running) {
                    runCatching { socket.close() }
                    return
                }
                mcSocket = socket
            }

            val pairingQuery = buildPtrQuery(PAIRING_QUERY_NAME, unicastResponse = false)
            val connectQuery = buildPtrQuery(CONNECT_QUERY_NAME, unicastResponse = false)
            val buf = ByteArray(2048)
            var lastSendMs = 0L

            while (running) {
                val now = System.currentTimeMillis()
                if (now - lastSendMs >= UDP_PROBE_INTERVAL_MS) {
                    lastSendMs = now
                    runCatching {
                        socket.send(DatagramPacket(pairingQuery, pairingQuery.size, v4Group, MDNS_PORT))
                        socket.send(DatagramPacket(connectQuery, connectQuery.size, v4Group, MDNS_PORT))
                    }.onFailure {
                        if (running) Log.d(TAG, "mDNS MC5353 v4 query send error: ${it.message}")
                    }
                    if (v6Group != null) {
                        runCatching {
                            socket.send(DatagramPacket(pairingQuery, pairingQuery.size, v6Group, MDNS_PORT))
                            socket.send(DatagramPacket(connectQuery, connectQuery.size, v6Group, MDNS_PORT))
                        }.onFailure {
                            if (running) Log.d(TAG, "mDNS MC5353 v6 query send error: ${it.message}")
                        }
                    }
                    checkStaleUdpPairing(now)
                }

                try {
                    val pkt = DatagramPacket(buf, buf.size)
                    socket.receive(pkt)
                    handleUdpPacket(pkt.address?.hostAddress, pkt.port, buf, pkt.length, "mc5353")
                } catch (_: SocketTimeoutException) {
                    // Normal wake-up to trigger next periodic probe.
                }
            }
        } catch (t: Throwable) {
            if (running) Log.w(TAG, "mDNS MC5353 loop stopped with error", t)
        } finally {
            runCatching { socket?.close() }
        }
    }

    private fun runUnicastQueryLoop() {
        var socket: MulticastSocket? = null
        try {
            val iface = findMulticastInterface(localIp)
            socket = MulticastSocket().apply {
                soTimeout = UDP_SO_TIMEOUT_MS
                timeToLive = 255
                @Suppress("DEPRECATION")
                runCatching { loopbackMode = false }
                runCatching { setOption(StandardSocketOptions.IP_MULTICAST_LOOP, true) }
                iface?.let { runCatching { networkInterface = it } }
            }
            Log.d(TAG, "mDNS QU started localPort=${socket.localPort} iface=${iface?.name}")

            synchronized(lock) {
                if (!running) {
                    runCatching { socket.close() }
                    return
                }
                quSocket = socket
            }

            val v4Group = InetAddress.getByName(MDNS_MULTICAST_ADDR)
            val v6Group = if (iface != null && hasIpv6Address(iface)) {
                runCatching { InetAddress.getByName(MDNS_MULTICAST_V6_ADDR) }.getOrNull()
            } else {
                null
            }
            val pairingQuery = buildPtrQuery(PAIRING_QUERY_NAME, unicastResponse = true)
            val connectQuery = buildPtrQuery(CONNECT_QUERY_NAME, unicastResponse = true)
            val buf = ByteArray(2048)
            var lastSendMs = 0L

            while (running) {
                val now = System.currentTimeMillis()
                if (now - lastSendMs >= UDP_PROBE_INTERVAL_MS) {
                    lastSendMs = now
                    runCatching {
                        socket.send(DatagramPacket(pairingQuery, pairingQuery.size, v4Group, MDNS_PORT))
                        socket.send(DatagramPacket(connectQuery, connectQuery.size, v4Group, MDNS_PORT))
                    }.onFailure {
                        if (running) Log.d(TAG, "mDNS QU v4 query send error: ${it.message}")
                    }
                    if (v6Group != null) {
                        runCatching {
                            socket.send(DatagramPacket(pairingQuery, pairingQuery.size, v6Group, MDNS_PORT))
                            socket.send(DatagramPacket(connectQuery, connectQuery.size, v6Group, MDNS_PORT))
                        }.onFailure {
                            if (running) Log.d(TAG, "mDNS QU v6 query send error: ${it.message}")
                        }
                    }
                    checkStaleUdpPairing(now)
                }

                try {
                    val pkt = DatagramPacket(buf, buf.size)
                    socket.receive(pkt)
                    handleUdpPacket(pkt.address?.hostAddress, pkt.port, buf, pkt.length, "qu")
                } catch (_: SocketTimeoutException) {
                    // Normal wake-up to trigger next periodic probe.
                }
            }
        } catch (t: Throwable) {
            if (running) Log.w(TAG, "mDNS QU loop stopped with error", t)
        } finally {
            runCatching { socket?.close() }
        }
    }

    @Suppress("DEPRECATION")
    private fun joinMulticastGroup(
        socket: MulticastSocket,
        group: InetAddress,
        iface: NetworkInterface?,
    ): Boolean {
        if (iface != null) {
            val joinedOnIface = runCatching {
                socket.joinGroup(InetSocketAddress(group, MDNS_PORT), iface)
            }.isSuccess
            if (joinedOnIface) return true
        }
        return runCatching {
            socket.joinGroup(group)
        }.isSuccess
    }

    private fun handleUdpPacket(
        srcHost: String?,
        srcPort: Int,
        buf: ByteArray,
        length: Int,
        tag: String,
    ) {
        // Ignore pure mDNS queries (QR bit == 0) so our own echoed queries aren't parsed.
        if (length >= 3 && (buf[2].toInt() and 0x80) == 0) return
        if (!matchesLocalHosts(listOfNotNull(srcHost), localIps)) return

        val parsed = parseMdnsPorts(buf, length)
        val seenAt = System.currentTimeMillis()
        if (parsed.pairingLost) {
            clearUdpPairingIfNeeded()
        } else if (parsed.pairingPort != null) {
            val changed = applyResolvedPort(
                isPairing = true,
                port = parsed.pairingPort,
                serviceName = null,
                fromUdp = true,
                seenAtMs = seenAt,
            )
            if (changed) {
                Log.i(TAG, "mDNS $tag discovered pairing port=${parsed.pairingPort} from $srcHost:$srcPort")
            }
        }
        if (parsed.connectLost) {
            clearConnectPort()
        } else if (parsed.connectPort != null) {
            val changed = applyResolvedPort(
                isPairing = false,
                port = parsed.connectPort,
                serviceName = null,
                fromUdp = true,
                seenAtMs = seenAt,
            )
            if (changed) {
                Log.i(TAG, "mDNS $tag discovered connect port=${parsed.connectPort} from $srcHost:$srcPort")
            }
        }

        if (parsed.pairingPort == null && parsed.connectPort == null && !parsed.pairingLost && !parsed.connectLost) {
            if (seenAt - lastNoSrvLogMs >= 5000L) {
                lastNoSrvLogMs = seenAt
                Log.d(TAG, "mDNS $tag local response without adb SRV: src=$srcHost:$srcPort len=$length")
            }
        }
    }

    fun invalidateConnectPort() {
        clearConnectPort()
    }

    private fun runLocalConnectProbeLoop() {
        try {
            // Brief head start for NSD/mDNS if Wireless Debugging just announced.
            Thread.sleep(LOCAL_PROBE_HEAD_START_MS)
        } catch (_: InterruptedException) {
            return
        }

        while (running) {
            if (connectPort != null) {
                try {
                    Thread.sleep(LOCAL_PROBE_KNOWN_POLL_MS)
                } catch (_: InterruptedException) {
                    return
                }
                continue
            }

            val startNs = System.nanoTime()
            val (found, scanned) = scanLocalAdbConnectPort()
            val elapsedMs = (System.nanoTime() - startNs) / 1_000_000L
            if (!running) return

            if (found != null) {
                Log.i(TAG, "Local ADB probe discovered connect port=$found (scanned $scanned ports in ${elapsedMs}ms)")
                applyResolvedPort(
                    isPairing = false,
                    port = found,
                    serviceName = null,
                    fromUdp = true,
                )
            } else {
                Log.d(TAG, "Local ADB probe found no connect port (scanned $scanned ports in ${elapsedMs}ms)")
                val deadline = System.currentTimeMillis() + LOCAL_PROBE_RETRY_MS
                while (running && connectPort == null && System.currentTimeMillis() < deadline) {
                    try {
                        Thread.sleep(250L)
                    } catch (_: InterruptedException) {
                        return
                    }
                }
            }
        }
    }

    private fun scanLocalAdbConnectPort(): Pair<Int?, Int> {
        val rangeText = runCatching { File(LOCAL_PORT_RANGE_PATH).readText() }.getOrNull()
        val ports = buildScanPorts(parseLocalPortRange(rangeText), hintPort)
        if (ports.isEmpty()) return null to 0

        val loopback = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
        val cursor = AtomicInteger(0)
        val foundPort = AtomicInteger(-1)
        val workerCount = minOf(LOCAL_PROBE_WORKERS, ports.size).coerceAtLeast(1)

        val workers = List(workerCount) { idx ->
            Thread({
                while (running && connectPort == null && foundPort.get() < 0) {
                    val i = cursor.getAndIncrement()
                    if (i >= ports.size) break
                    val port = ports[i]
                    if (isLocalPortOpen(loopback, port) && probeAdbTlsConnect(loopback, port)) {
                        foundPort.compareAndSet(-1, port)
                        break
                    }
                }
            }, "SofadropAdbProbeWorker-$idx").apply {
                isDaemon = true
                start()
            }
        }

        for (w in workers) {
            try {
                w.join()
            } catch (_: InterruptedException) {
                workers.forEach { it.interrupt() }
                Thread.currentThread().interrupt()
                return null to cursor.get().coerceAtMost(ports.size)
            }
        }

        val scanned = cursor.get().coerceAtMost(ports.size)
        return foundPort.get().takeIf { it in 1..65535 } to scanned
    }

    private fun applyResolvedPort(
        isPairing: Boolean,
        port: Int,
        serviceName: String?,
        fromUdp: Boolean,
        seenAtMs: Long = System.currentTimeMillis(),
    ): Boolean {
        var changed = false
        synchronized(stateLock) {
            if (isPairing) {
                if (pairingPort != port) {
                    pairingPort = port
                    changed = true
                }
                if (serviceName != null) {
                    pairingServiceName = serviceName
                    pairingFromUdp = false
                } else if (fromUdp) {
                    lastPairingUdpMs = seenAtMs
                    if (pairingServiceName == null) pairingFromUdp = true
                }
            } else {
                if (connectPort != port) {
                    connectPort = port
                    changed = true
                }
                if (serviceName != null) connectServiceName = serviceName
            }
        }
        if (changed) notifyState()
        return changed
    }

    private fun checkStaleUdpPairing(nowMs: Long) {
        var changed = false
        synchronized(stateLock) {
            if (pairingPort != null && pairingFromUdp && nowMs - lastPairingUdpMs > UDP_PAIRING_STALE_MS) {
                pairingPort = null
                pairingFromUdp = false
                changed = true
            }
        }
        if (changed) notifyState()
    }

    private fun clearUdpPairingIfNeeded() {
        var changed = false
        synchronized(stateLock) {
            if (pairingPort != null) {
                pairingPort = null
                pairingServiceName = null
                pairingFromUdp = false
                changed = true
            }
        }
        if (changed) notifyState()
    }

    private fun clearConnectPort() {
        var changed = false
        synchronized(stateLock) {
            if (connectPort != null) {
                connectPort = null
                connectServiceName = null
                changed = true
            }
        }
        if (changed) notifyState()
    }

    private fun notifyState() {
        onChanged(pairingPort, connectPort)
    }

    data class MdnsPorts(
        val pairingPort: Int? = null,
        val connectPort: Int? = null,
        val pairingLost: Boolean = false,
        val connectLost: Boolean = false,
    )

    companion object {
        private const val TAG = "SofadropCompanion"
        const val PAIRING_SERVICE_TYPE = "_adb-tls-pairing._tcp."
        const val CONNECT_SERVICE_TYPE = "_adb-tls-connect._tcp."
        const val PAIRING_QUERY_NAME = "_adb-tls-pairing._tcp.local"
        const val CONNECT_QUERY_NAME = "_adb-tls-connect._tcp.local"

        private const val MDNS_MULTICAST_ADDR = "224.0.0.251"
        private const val MDNS_MULTICAST_V6_ADDR = "ff02::fb"
        private const val MDNS_PORT = 5353
        private const val DNS_TYPE_PTR = 12
        private const val DNS_TYPE_SRV = 33
        private const val UDP_SO_TIMEOUT_MS = 1000
        private const val UDP_PROBE_INTERVAL_MS = 1500L
        private const val UDP_PAIRING_STALE_MS = 6000L
        private const val LOCAL_PORT_RANGE_PATH = "/proc/sys/net/ipv4/ip_local_port_range"
        private const val LOCAL_PROBE_WORKERS = 20
        private const val LOCAL_PROBE_HEAD_START_MS = 250L
        private const val LOCAL_PROBE_KNOWN_POLL_MS = 1000L
        private const val LOCAL_PROBE_RETRY_MS = 3000L
        private const val LOCAL_PROBE_CONNECT_TIMEOUT_MS = 150
        private const val LOCAL_PROBE_READ_TIMEOUT_MS = 300

        @Volatile private var rawOsSupported = true

        internal val ADB_CNXN_PACKET: ByteArray = byteArrayOf(
            0x43, 0x4E, 0x58, 0x4E, // command = 'CNXN' (0x4E584E43)
            0x01, 0x00, 0x00, 0x01, // arg0 = A_VERSION (0x01000001)
            0x00, 0x00, 0x10, 0x00, // arg1 = MAX_PAYLOAD (1MB)
            0x07, 0x00, 0x00, 0x00, // data_length = 7 ("host::\0")
            0x32, 0x02, 0x00, 0x00, // data_crc32 = 562
            0xBC.toByte(), 0xB1.toByte(), 0xA7.toByte(), 0xB1.toByte(), // magic = ~0x4E584E43
            'h'.code.toByte(), 'o'.code.toByte(), 's'.code.toByte(), 't'.code.toByte(),
            ':'.code.toByte(), ':'.code.toByte(), 0x00,
        )

        internal fun isAdbStlsResponse(buf: ByteArray, len: Int = buf.size): Boolean {
            if (len < 24 || buf.size < 24) return false
            return buf[0] == 0x53.toByte() &&
                buf[1] == 0x54.toByte() &&
                buf[2] == 0x4C.toByte() &&
                buf[3] == 0x53.toByte() &&
                buf[20] == 0xAC.toByte() &&
                buf[21] == 0xAB.toByte() &&
                buf[22] == 0xB3.toByte() &&
                buf[23] == 0xAC.toByte()
        }

        internal fun parseLocalPortRange(text: String?): IntRange {
            val defaultRange = 32768..60999
            if (text.isNullOrBlank()) return defaultRange
            val parts = text.trim().split(Regex("\\s+"))
            val start = parts.getOrNull(0)?.toIntOrNull() ?: return defaultRange
            val end = parts.getOrNull(1)?.toIntOrNull() ?: return defaultRange
            if (start !in 1024..65535 || end !in start..65535) return defaultRange
            return start..end
        }

        internal fun buildScanPorts(range: IntRange, hintPort: Int? = null): IntArray {
            val cleanHint = hintPort?.takeIf { it in 1024..65535 }
            val slices = mutableListOf<IntRange>()
            val primaryStart = maxOf(range.first, 32768)
            val primaryEnd = minOf(range.last, 49151)
            if (primaryStart <= primaryEnd) slices += primaryStart..primaryEnd

            val upperStart = maxOf(range.first, 49152)
            if (upperStart <= range.last) slices += upperStart..range.last

            val lowerEnd = minOf(range.last, 32767)
            if (range.first <= lowerEnd) slices += range.first..lowerEnd

            if (range.first > 30000) {
                val extraEnd = minOf(range.first - 1, 32767)
                if (30000 <= extraEnd) slices += 30000..extraEnd
            }

            val hintInSlices = cleanHint != null && slices.any { cleanHint in it }
            val total = slices.sumOf { it.last - it.first + 1 } +
                if (cleanHint != null && !hintInSlices) 1 else 0
            val result = IntArray(total)
            var idx = 0
            if (cleanHint != null) {
                result[idx++] = cleanHint
            }
            for (slice in slices) {
                for (p in slice) {
                    if (p != cleanHint) {
                        result[idx++] = p
                    }
                }
            }
            return result
        }

        internal fun isLocalPortOpen(loopback: InetAddress, port: Int): Boolean {
            if (rawOsSupported) {
                try {
                    val fd = Os.socket(OsConstants.AF_INET, OsConstants.SOCK_STREAM, 0)
                    return try {
                        Os.connect(fd, loopback, port)
                        true
                    } catch (_: ErrnoException) {
                        false
                    } finally {
                        runCatching { Os.close(fd) }
                    }
                } catch (_: Throwable) {
                    // Android stubs in JVM unit tests throw RuntimeException / UnsatisfiedLinkError.
                    rawOsSupported = false
                }
            }
            val socket = Socket()
            return try {
                socket.connect(InetSocketAddress(loopback, port), LOCAL_PROBE_CONNECT_TIMEOUT_MS)
                true
            } catch (_: Throwable) {
                false
            } finally {
                runCatching { socket.close() }
            }
        }

        internal fun probeAdbTlsConnect(
            host: InetAddress,
            port: Int,
            connectTimeoutMs: Int = LOCAL_PROBE_CONNECT_TIMEOUT_MS,
            readTimeoutMs: Int = LOCAL_PROBE_READ_TIMEOUT_MS,
        ): Boolean {
            val socket = Socket()
            return try {
                socket.connect(InetSocketAddress(host, port), connectTimeoutMs)
                probeAdbTlsConnect(socket, readTimeoutMs)
            } catch (_: Throwable) {
                false
            } finally {
                runCatching { socket.close() }
            }
        }

        internal fun probeAdbTlsConnect(
            socket: Socket,
            readTimeoutMs: Int = LOCAL_PROBE_READ_TIMEOUT_MS,
        ): Boolean {
            return try {
                socket.soTimeout = readTimeoutMs
                val out = socket.getOutputStream()
                out.write(ADB_CNXN_PACKET)
                out.flush()
                val input = socket.getInputStream()
                val reply = ByteArray(24)
                var read = 0
                while (read < reply.size) {
                    val n = input.read(reply, read, reply.size - read)
                    if (n <= 0) break
                    read += n
                }
                isAdbStlsResponse(reply, read)
            } catch (_: Throwable) {
                false
            }
        }

        internal fun normalizeHost(host: String?): String? =
            host?.trim()
                ?.removePrefix("/")
                ?.substringBefore('%')
                ?.lowercase(Locale.ROOT)
                ?.removePrefix("::ffff:")
                ?.takeIf { it.isNotEmpty() }

        private fun hasIpv6Address(iface: NetworkInterface): Boolean =
            iface.inetAddresses.toList().any { it is Inet6Address }

        fun collectLocalIps(localIp: String?): Set<String> = buildSet {
            normalizeHost(localIp)?.let { add(it) }
            runCatching {
                NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                    .filter { it.isUp }
                    .flatMap { it.inetAddresses.toList() }
                    .mapNotNullTo(this) { normalizeHost(it.hostAddress) }
            }
        }

        private fun findMulticastInterface(localIp: String?): NetworkInterface? = runCatching {
            val all = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { it.isUp && !it.isLoopback }
            val wanted = normalizeHost(localIp)
            if (wanted != null) {
                all.firstOrNull { ni ->
                    ni.inetAddresses.toList().any { normalizeHost(it.hostAddress) == wanted }
                }?.let { return it }
            }
            all.firstOrNull { ni ->
                ni.supportsMulticast() && ni.inetAddresses.toList().any { it is Inet4Address }
            }
        }.getOrNull()

        fun matchesLocalHost(resolvedHost: String?, localIp: String?): Boolean =
            matchesLocalHosts(listOfNotNull(resolvedHost), listOfNotNull(localIp).toSet())

        fun matchesLocalHosts(resolvedHosts: Collection<String>, localIps: Set<String>): Boolean {
            val normalized = resolvedHosts.mapNotNull(::normalizeHost)
            if (normalized.isEmpty()) return false
            if (normalized.any { it == "127.0.0.1" || it == "::1" || it == "0:0:0:0:0:0:0:1" }) return true
            val cleanLocal = localIps.mapNotNull(::normalizeHost).toSet()
            if (cleanLocal.isEmpty()) return true
            return normalized.any { it in cleanLocal }
        }

        fun buildPtrQuery(serviceType: String, unicastResponse: Boolean = true): ByteArray {
            val out = ByteArrayOutputStream(64)
            // DNS Header: ID=0, Flags=0, QDCOUNT=1, AN/NS/AR=0
            out.write(byteArrayOf(0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0))
            for (label in serviceType.trim('.').split('.')) {
                if (label.isEmpty()) continue
                val bytes = label.toByteArray(StandardCharsets.UTF_8)
                out.write(bytes.size and 0xFF)
                out.write(bytes)
            }
            out.write(0) // root terminator
            out.write(0)
            out.write(DNS_TYPE_PTR)
            out.write(if (unicastResponse) 0x80 else 0x00)
            out.write(0x01) // IN class (+ QU bit)
            return out.toByteArray()
        }

        fun parseMdnsPorts(packet: ByteArray, length: Int = packet.size): MdnsPorts {
            val len = length.coerceAtMost(packet.size)
            if (len < 12) return MdnsPorts()

            val qdCount = ((packet[4].toInt() and 0xFF) shl 8) or (packet[5].toInt() and 0xFF)
            val anCount = ((packet[6].toInt() and 0xFF) shl 8) or (packet[7].toInt() and 0xFF)
            val nsCount = ((packet[8].toInt() and 0xFF) shl 8) or (packet[9].toInt() and 0xFF)
            val arCount = ((packet[10].toInt() and 0xFF) shl 8) or (packet[11].toInt() and 0xFF)
            val rrTotal = anCount + nsCount + arCount

            var pos = 12
            repeat(qdCount) {
                val (_, next) = decodeName(packet, len, pos) ?: return MdnsPorts()
                pos = next + 4
                if (pos > len) return MdnsPorts()
            }

            var pairingPort: Int? = null
            var connectPort: Int? = null
            var pairingLost = false
            var connectLost = false

            repeat(rrTotal) {
                if (pos >= len) return MdnsPorts(pairingPort, connectPort, pairingLost, connectLost)
                val (owner, afterName) = decodeName(packet, len, pos)
                    ?: return MdnsPorts(pairingPort, connectPort, pairingLost, connectLost)
                if (afterName + 10 > len) return MdnsPorts(pairingPort, connectPort, pairingLost, connectLost)

                val rtype = ((packet[afterName].toInt() and 0xFF) shl 8) or (packet[afterName + 1].toInt() and 0xFF)
                val ttl = ((packet[afterName + 4].toLong() and 0xFF) shl 24) or
                    ((packet[afterName + 5].toLong() and 0xFF) shl 16) or
                    ((packet[afterName + 6].toLong() and 0xFF) shl 8) or
                    (packet[afterName + 7].toLong() and 0xFF)
                val rdLength = ((packet[afterName + 8].toInt() and 0xFF) shl 8) or (packet[afterName + 9].toInt() and 0xFF)
                val rdStart = afterName + 10
                val rdEnd = rdStart + rdLength
                if (rdEnd > len) return MdnsPorts(pairingPort, connectPort, pairingLost, connectLost)

                if (rtype == DNS_TYPE_SRV && rdLength >= 6) {
                    val lower = owner.lowercase(Locale.ROOT)
                    val isPairing = lower.contains("._adb-tls-pairing._tcp")
                    val isConnect = lower.contains("._adb-tls-connect._tcp")
                    if (isPairing || isConnect) {
                        val srvPort = ((packet[rdStart + 4].toInt() and 0xFF) shl 8) or
                            (packet[rdStart + 5].toInt() and 0xFF)
                        if (ttl == 0L) {
                            if (isPairing) pairingLost = true
                            if (isConnect) connectLost = true
                        } else if (srvPort in 1..65535) {
                            if (isPairing) {
                                pairingPort = srvPort
                                pairingLost = false
                            }
                            if (isConnect) {
                                connectPort = srvPort
                                connectLost = false
                            }
                        }
                    }
                }
                pos = rdEnd
            }

            return MdnsPorts(pairingPort, connectPort, pairingLost, connectLost)
        }

        internal fun decodeName(p: ByteArray, length: Int, startPos: Int): Pair<String, Int>? {
            val sb = StringBuilder()
            var pos = startPos
            var endPos = -1
            var hops = 0
            while (pos < length && hops < 16) {
                val lenByte = p[pos].toInt() and 0xFF
                if (lenByte == 0) {
                    if (endPos < 0) endPos = pos + 1
                    return sb.toString() to endPos
                }
                if ((lenByte and 0xC0) == 0xC0) {
                    if (pos + 1 >= length) return null
                    val offset = ((lenByte and 0x3F) shl 8) or (p[pos + 1].toInt() and 0xFF)
                    if (offset >= length) return null
                    if (endPos < 0) endPos = pos + 2
                    pos = offset
                    hops++
                    continue
                }
                if ((lenByte and 0xC0) != 0) return null
                pos++
                if (pos + lenByte > length) return null
                if (sb.isNotEmpty()) sb.append('.')
                for (i in 0 until lenByte) {
                    sb.append((p[pos + i].toInt() and 0xFF).toChar())
                }
                pos += lenByte
            }
            return null
        }
    }
}
