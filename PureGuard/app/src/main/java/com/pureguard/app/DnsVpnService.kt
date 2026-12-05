package com.pureguard.app

import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.VpnService
import android.os.ParcelFileDescriptor
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/**
 * Local VPN that only captures DNS traffic. Blocked domains get NXDOMAIN; everything else is
 * forwarded to family-filter DNS servers (with fallbacks) and cached for 2 minutes.
 */
class DnsVpnService : VpnService() {
    companion object {
        @Volatile var running = false
        private const val FAKE_DNS = "10.111.0.1"
        private val UPSTREAMS = listOf("1.1.1.3", "185.228.168.10")
        private const val CACHE_MS = 120_000L
        private const val TIMEOUT_MS = 1000
    }

    private var tun: ParcelFileDescriptor? = null
    private val pool = Executors.newFixedThreadPool(16)
    private val cache = ConcurrentHashMap<String, Pair<ByteArray, Long>>()

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!running) start()
        return START_STICKY
    }

    private fun start() {
        tun = Builder().setSession("PureGuard")
            .addAddress("10.111.0.2", 32)
            .addDnsServer(FAKE_DNS)
            .addRoute(FAKE_DNS, 32)
            .establish() ?: return
        running = true
        thread(name = "pg-dns") { loop() }
    }

    private fun loop() {
        val fd = tun?.fileDescriptor ?: return
        val inp = FileInputStream(fd)
        val out = FileOutputStream(fd)
        val buf = ByteArray(32767)
        try {
            while (running) {
                val n = inp.read(buf)
                if (n <= 0) continue
                val pkt = buf.copyOf(n)
                pool.execute { try { handle(pkt, out) } catch (_: Exception) {} }
            }
        } catch (_: Exception) {}
        running = false
    }

    @Volatile private var failCount = 0
    @Volatile private var filterDownUntil = 0L
    @Volatile private var netDns: List<String> = emptyList()
    @Volatile private var netDnsAt = 0L

    /** DNS servers of the real Wi-Fi / mobile network (used when campus Wi-Fi blocks outside DNS). */
    @Suppress("DEPRECATION")
    private fun networkDns(): List<String> {
        val now = System.currentTimeMillis()
        if (now - netDnsAt < 30_000L && netDns.isNotEmpty()) return netDns
        val out = LinkedHashSet<String>()
        try {
            val cm = getSystemService(ConnectivityManager::class.java)
            for (n in cm.allNetworks) {
                val caps = cm.getNetworkCapabilities(n) ?: continue
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
                if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) continue
                val lp = cm.getLinkProperties(n) ?: continue
                for (a in lp.dnsServers) a.hostAddress?.let { out.add(it) }
            }
        } catch (_: Exception) {}
        netDns = out.toList(); netDnsAt = now
        return netDns
    }

    private fun ask(server: String, dns: ByteArray, timeout: Int): ByteArray? {
        val s = DatagramSocket()
        return try {
            protect(s)
            s.soTimeout = timeout
            s.send(DatagramPacket(dns, dns.size, InetAddress.getByName(server), 53))
            val rb = ByteArray(4096)
            val rp = DatagramPacket(rb, rb.size)
            s.receive(rp)
            rb.copyOf(rp.length)
        } catch (_: Exception) { null } finally { s.close() }
    }

    private fun forward(dns: ByteArray): ByteArray? {
        val now = System.currentTimeMillis()
        if (now >= filterDownUntil) {
            for (server in UPSTREAMS) {
                val r = ask(server, dns, TIMEOUT_MS)
                if (r != null) { failCount = 0; return r }
            }
            // Filter servers unreachable (campus Wi-Fi blocks them): use the network's own DNS for 5 minutes
            if (++failCount >= 3) { filterDownUntil = now + 5 * 60_000L; failCount = 0 }
        }
        for (server in networkDns()) {
            val r = ask(server, dns, 2000)
            if (r != null) return r
        }
        return null
    }

    private fun handle(p: ByteArray, out: FileOutputStream) {
        if ((p[0].toInt() shr 4) != 4) return
        val ihl = (p[0].toInt() and 0x0F) * 4
        if (p[9].toInt() != 17) return
        val dstPort = ((p[ihl + 2].toInt() and 0xFF) shl 8) or (p[ihl + 3].toInt() and 0xFF)
        if (dstPort != 53) return
        val dns = p.copyOfRange(ihl + 8, p.size)
        if (dns.size < 17) return

        var i = 12
        val sb = StringBuilder()
        while (i < dns.size && dns[i].toInt() != 0) {
            val len = dns[i].toInt() and 0xFF
            if (i + 1 + len > dns.size) return
            sb.append(String(dns, i + 1, len)).append('.')
            i += len + 1
        }
        val qEnd = i + 1 + 4
        if (qEnd > dns.size) return
        val name = sb.toString().trimEnd('.')

        val resp: ByteArray = if (Blocklist.isBlockedDomain(name)) {
            val r = dns.copyOf(qEnd)
            r[2] = 0x81.toByte(); r[3] = 0x83.toByte()          // response, NXDOMAIN
            r[6] = 0; r[7] = 0; r[8] = 0; r[9] = 0; r[10] = 0; r[11] = 0
            r
        } else {
            val key = name.lowercase() + ":" + dns[qEnd - 4] + ":" + dns[qEnd - 3]
            val cached = cache[key]
            if (cached != null && System.currentTimeMillis() - cached.second < CACHE_MS) {
                val r = cached.first.copyOf()
                r[0] = dns[0]; r[1] = dns[1]                       // keep the caller's query id
                r
            } else {
                val r = forward(dns) ?: return
                if (r.size > 12 && (r[3].toInt() and 0x0F) == 0) {
                    if (cache.size > 2000) cache.clear()
                    cache[key] = Pair(r, System.currentTimeMillis())
                }
                r
            }
        }

        // Build IPv4 + UDP reply (swap src/dst)
        val total = 20 + 8 + resp.size
        val o = ByteArray(total)
        o[0] = 0x45; o[2] = (total shr 8).toByte(); o[3] = total.toByte()
        o[8] = 64; o[9] = 17
        System.arraycopy(p, 16, o, 12, 4)
        System.arraycopy(p, 12, o, 16, 4)
        var sum = 0
        for (k in 0 until 20 step 2) sum += ((o[k].toInt() and 0xFF) shl 8) or (o[k + 1].toInt() and 0xFF)
        while (sum shr 16 != 0) sum = (sum and 0xFFFF) + (sum shr 16)
        val ck = sum.inv() and 0xFFFF
        o[10] = (ck shr 8).toByte(); o[11] = ck.toByte()
        o[20] = 0; o[21] = 53
        o[22] = p[ihl]; o[23] = p[ihl + 1]
        val ul = 8 + resp.size
        o[24] = (ul shr 8).toByte(); o[25] = ul.toByte()
        System.arraycopy(resp, 0, o, 28, resp.size)
        synchronized(out) { out.write(o) }
    }

    override fun onDestroy() {
        running = false
        tun?.close()
        super.onDestroy()
    }
    override fun onRevoke() { running = false; super.onRevoke() }
}
