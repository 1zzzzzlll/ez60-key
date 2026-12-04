package net.neet.zoom.core.network.dns

import okhttp3.Dns
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.UnknownHostException
import kotlin.random.Random

/**
 * `m.iov.changan.com.cn` 只有 A 记录、没有 AAAA。
 * 小米 Wi‑Fi 开了 IPv6 时，系统解析器会先查 AAAA，失败就直接抛
 * `Unable to resolve host ... No address associated with hostname`，连 IPv4 都不试。
 *
 * 系统能解出 IPv4 就用系统的；否则用阿里 / DNSPod 只查 A。
 */
object PreferIpv4Dns : Dns {
    private val publicDns = listOf("223.5.5.5", "119.29.29.29")

    override fun lookup(hostname: String): List<InetAddress> {
        if (hostname.isBlank()) throw UnknownHostException("empty hostname")
        val system = runCatching { Dns.SYSTEM.lookup(hostname) }.getOrNull().orEmpty()
        val v4 = system.filterIsInstance<Inet4Address>()
        if (v4.isNotEmpty()) return v4 + system.filter { it !is Inet4Address }
        publicDns.forEach { server ->
            val found = runCatching { UdpALookup.query(hostname, server) }.getOrNull()
            if (!found.isNullOrEmpty()) return found
        }
        if (system.isNotEmpty()) return system
        throw UnknownHostException(hostname)
    }
}

private object UdpALookup {
    fun query(hostname: String, server: String, timeoutMs: Int = 1_500): List<InetAddress> {
        val id = Random.nextInt(0, 0x10000)
        val payload = encodeQuery(hostname, id)
        DatagramSocket().use { socket ->
            socket.soTimeout = timeoutMs
            val dest = InetAddress.getByName(server)
            socket.send(DatagramPacket(payload, payload.size, dest, 53))
            val buf = ByteArray(512)
            val incoming = DatagramPacket(buf, buf.size)
            socket.receive(incoming)
            return parseA(buf, incoming.length, id, hostname)
        }
    }

    private fun encodeQuery(hostname: String, id: Int): ByteArray {
        val labels = hostname.trimEnd('.').split('.')
        val size = 12 + labels.sumOf { 1 + it.length } + 1 + 4
        val out = ByteArray(size)
        out[0] = (id shr 8).toByte()
        out[1] = id.toByte()
        out[2] = 0x01
        out[5] = 0x01
        var i = 12
        labels.forEach { label ->
            out[i++] = label.length.toByte()
            label.forEach { ch -> out[i++] = ch.code.toByte() }
        }
        out[i] = 0
        out[i + 2] = 1
        out[i + 4] = 1
        return out
    }

    private fun parseA(buf: ByteArray, length: Int, expectId: Int, hostname: String): List<InetAddress> {
        if (length < 12) return emptyList()
        val id = ((buf[0].toInt() and 0xff) shl 8) or (buf[1].toInt() and 0xff)
        if (id != expectId) return emptyList()
        val rcode = buf[3].toInt() and 0x0f
        if (rcode != 0) return emptyList()
        val qd = ((buf[4].toInt() and 0xff) shl 8) or (buf[5].toInt() and 0xff)
        val an = ((buf[6].toInt() and 0xff) shl 8) or (buf[7].toInt() and 0xff)
        var offset = 12
        repeat(qd) { offset = skipName(buf, length, offset) + 4 }
        val out = ArrayList<InetAddress>(an)
        repeat(an) {
            offset = skipName(buf, length, offset)
            if (offset + 10 > length) return out
            val type = ((buf[offset].toInt() and 0xff) shl 8) or (buf[offset + 1].toInt() and 0xff)
            val rdlen = ((buf[offset + 8].toInt() and 0xff) shl 8) or (buf[offset + 9].toInt() and 0xff)
            offset += 10
            if (type == 1 && rdlen == 4 && offset + 4 <= length) {
                val ip = ByteArray(4)
                System.arraycopy(buf, offset, ip, 0, 4)
                out += InetAddress.getByAddress(hostname, ip)
            }
            offset += rdlen
        }
        return out
    }

    private fun skipName(buf: ByteArray, length: Int, start: Int): Int {
        var i = start
        while (i < length) {
            val len = buf[i].toInt() and 0xff
            when {
                len == 0 -> return i + 1
                len and 0xc0 == 0xc0 -> return i + 2
                else -> i += 1 + (len and 0x3f)
            }
        }
        return length
    }
}
