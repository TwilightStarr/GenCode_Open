package com.gencode.app.server.pairing

import com.gencode.app.core.pairing.PairingParseResult
import com.gencode.app.core.pairing.PairingPayload
import com.gencode.app.server.net.DeviceAddress

/**
 * QR'a girecek bilgiyi hazırlar.
 *
 * Varsayılan olarak ([allowLan] = false) yalnızca Tailscale adresleri girer: yerel ağ (Wi-Fi) trafiği şifresiz
 * olduğundan kumanda token'ı oraya göndermemelidir. [allowLan] açıksa Tailscale IP'si (varsa) başta olmak
 * üzere tüm adresler girer ve QR, kumandaya yerel ağa izin verildiğini bildirir (`lan`).
 * Uygun adres yoksa ya da bilgi geçersizse null (QR gösterilmez).
 */
fun buildPairingPayload(
    deviceName: String,
    addresses: List<DeviceAddress>,
    port: Int,
    token: String?,
    allowLan: Boolean = false,
): PairingPayload? {
    if (token.isNullOrEmpty()) return null
    val usable = if (allowLan) addresses else addresses.filter { it.isTailscale }
    val hosts = usable.sortedByDescending { it.isTailscale }.map { it.ip }
    return (PairingPayload.validate(deviceName, hosts, port, token, allowLan) as? PairingParseResult.Ok)?.payload
}
