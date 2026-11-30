package io.nekohasekai.sagernet.fmt.wireguard

import moe.matsuri.nb4a.SingBoxOptions
import moe.matsuri.nb4a.SingBoxOptions.EndpointWireGuardPeer
import moe.matsuri.nb4a.utils.JavaUtil.gson
import moe.matsuri.nb4a.utils.Util
import moe.matsuri.nb4a.utils.listByLineOrComma

fun genReserved(anyStr: String): String {
    try {
        val list = anyStr.listByLineOrComma()
        val ba = ByteArray(3)
        if (list.size == 3) {
            list.forEachIndexed { index, s ->
                val i = s
                    .replace("[", "")
                    .replace("]", "")
                    .replace(" ", "")
                    .toIntOrNull() ?: return anyStr
                ba[index] = i.toByte()
            }
            return Util.b64EncodeOneLine(ba)
        } else {
            return anyStr
        }
    } catch (e: Exception) {
        return anyStr
    }
}

internal fun parseClashWireGuard(proxy: Map<String, Any?>): WireGuardBean {
    val fields = proxy.mapKeys { it.key.replace('_', '-') }
    val addresses = listOf("ip" to 32, "ipv6" to 128).mapNotNull { (key, prefix) ->
        fields[key]?.toString()?.let { if ('/' in it) it else "$it/$prefix" }
    }
    require(addresses.isNotEmpty()) { "Missing WireGuard interface address" }
    val bean = WireGuardBean().apply {
        initializeDefaultValues()
        name = fields["name"]?.toString().orEmpty()
        localAddress = addresses.joinToString("\n")
        privateKey = requireNotNull(fields["private-key"]) { "Missing WireGuard private key" }.toString()
        fields["mtu"]?.let { mtu = it.toString().toInt() }
    }
    val peers = fields["peers"]?.let { it as List<*> } ?: listOf(emptyMap<String, Any?>())
    require(peers.isNotEmpty()) { "Empty WireGuard peer list" }
    val parsed = peers.map { entry ->
        val peer = fields + (entry as Map<*, *>).mapKeys { it.key.toString().replace('_', '-') }
        EndpointWireGuardPeer().apply {
            address = requireNotNull(peer["server"]) { "Missing WireGuard peer address" }.toString()
            port = peer["port"]?.toString()?.toIntOrNull()?.takeIf { it in 1..65535 }
                ?: error("Invalid WireGuard peer port")
            public_key = requireNotNull(peer["public-key"]) { "Missing WireGuard peer public key" }.toString()
            pre_shared_key = (peer["pre-shared-key"] ?: peer["preshared-key"])?.toString()
            val allowed = peer["allowed-ips"]
            allowed_ips = when (allowed) {
                null -> listOf("0.0.0.0/0", "::/0")
                is List<*> -> allowed.map { it.toString() }
                else -> allowed.toString().listByLineOrComma()
            }
            persistent_keepalive_interval = peer["persistent-keepalive"]?.toString()?.toInt()
            peer["reserved"]?.let {
                val value = if (it is List<*>) it.joinToString(",") else it.toString()
                reserved = genReserved(value)
            }
        }
    }
    val first = parsed.first()
    bean.serverAddress = first.address
    bean.serverPort = first.port
    bean.peerPublicKey = first.public_key
    bean.peerPreSharedKey = first.pre_shared_key.orEmpty()
    bean.allowedIPs = first.allowed_ips.joinToString("\n")
    bean.persistentKeepalive = first.persistent_keepalive_interval ?: 0
    bean.reserved = first.reserved.orEmpty()
    if (parsed.size > 1) bean.additionalPeersJson = gson.toJson(parsed.drop(1))
    return bean
}

fun buildSingBoxEndpointWireguardBean(bean: WireGuardBean): SingBoxOptions.Endpoint_WireGuardOptions {
    return SingBoxOptions.Endpoint_WireGuardOptions().apply {
        type = "wireguard"
        address = bean.localAddress.listByLineOrComma()
        private_key = bean.privateKey
        mtu = bean.mtu
        val first = EndpointWireGuardPeer().apply {
            address = bean.serverAddress
            port = bean.serverPort
            public_key = bean.peerPublicKey
            pre_shared_key = bean.peerPreSharedKey
            allowed_ips = bean.allowedIPs.listByLineOrComma()
            persistent_keepalive_interval = bean.persistentKeepalive.takeIf { it > 0 }
            if (bean.reserved.isNotBlank()) reserved = genReserved(bean.reserved)
        }
        peers = if (bean.additionalPeersJson.isBlank()) listOf(first) else {
            listOf(first) + gson.fromJson(bean.additionalPeersJson, Array<EndpointWireGuardPeer>::class.java)
        }
    }
}
