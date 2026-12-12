package com.gencode.app.server.net

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

/**
 * Sunucuya hangi ağdan gelen isteklerin kabul edileceği.
 *
 * Kumanda sunucuya düz HTTP ile bağlanır ve her istekte `Authorization: Bearer <token>` gönderir. Tailscale
 * (WireGuard) tüneli bu trafiği şifreler; yerel ağ (Wi-Fi) ise şifrelemez, yani aynı ağdaki biri token'ı
 * yakalayıp tablette komut çalıştırabilir. Bu yüzden varsayılan olarak yalnızca Tailscale ve loopback
 * (127.0.0.1, ::1) üzerinden gelen isteklere izin verilir. Yerel ağ erişimi ayarlardan açıkça açılmalıdır.
 */
object NetworkPolicy {

    /** Ktor'un verdiği adresi ("/192.168.1.2", "[::1]", "fe80::1%wlan0") sadeleştirir. */
    fun normalize(address: String): String =
        address.trim().removePrefix("/").removePrefix("[").substringBefore('%').removeSuffix("]").lowercase()

    /** Loopback mu (127.0.0.0/8, ::1, "localhost"). */
    fun isLoopback(address: String): Boolean {
        val a = normalize(address)
        if (a == "localhost") return true
        return parseLiteral(a)?.isLoopbackAddress == true
    }

    /** Tailscale adresi mi: 100.64.0.0/10 ya da fd7a:115c:a1e0::/48. */
    fun isTailscale(address: String): Boolean {
        val ip = parseLiteral(normalize(address)) ?: return false
        val b = ip.address
        return when (ip) {
            is Inet4Address -> (b[0].toInt() and 0xFF) == 100 && (b[1].toInt() and 0xC0) == 0x40
            is Inet6Address -> (b[0].toInt() and 0xFF) == 0xFD && (b[1].toInt() and 0xFF) == 0x7A &&
                (b[2].toInt() and 0xFF) == 0x11 && (b[3].toInt() and 0xFF) == 0x5C &&
                (b[4].toInt() and 0xFF) == 0xA1 && (b[5].toInt() and 0xFF) == 0xE0
            else -> false
        }
    }

    /** Şifreli tünel ya da aynı cihaz: token'ın açıkta gitmediği adresler. */
    fun isTrusted(address: String): Boolean = isLoopback(address) || isTailscale(address)

    /**
     * İstek kabul edilsin mi? [localAddress] isteğin geldiği arayüzün adresi, [remoteAddress] istemcinin adresi.
     * Yerel ağ kapalıyken ikisinin de güvenilir (Tailscale/loopback) olması gerekir.
     */
    fun allows(localAddress: String, remoteAddress: String, lanAllowed: Boolean): Boolean =
        lanAllowed || (isTrusted(localAddress) && isTrusted(remoteAddress))

    /**
     * Yalnızca IP literal'lerini çözer (DNS sorgusu yapmaz). IP olmayan her şey için null.
     */
    private fun parseLiteral(a: String): InetAddress? {
        if (a.isEmpty() || a.any { !(it.isDigit() || it in 'a'..'f' || it == '.' || it == ':') }) return null
        // IPv4: yalnızca rakam ve 3 nokta ("dead.beef.cafe.face" gibi bir ad DNS'e gitmesin).
        if (':' !in a && (a.count { it == '.' } != 3 || a.any { !(it.isDigit() || it == '.') })) return null
        return runCatching { InetAddress.getByName(a) }.getOrNull()
    }
}
