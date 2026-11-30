package moe.matsuri.nb4a

import com.esotericsoftware.kryo.io.ByteBufferInput
import com.esotericsoftware.kryo.io.ByteBufferOutput
import io.nekohasekai.sagernet.database.RuleEntity
import io.nekohasekai.sagernet.database.SubscriptionBean
import io.nekohasekai.sagernet.fmt.dnsMatch
import io.nekohasekai.sagernet.fmt.wireguard.buildSingBoxEndpointWireguardBean
import io.nekohasekai.sagernet.fmt.wireguard.parseClashWireGuard
import org.junit.Assert.*
import org.junit.Test

class RouteAndImportTest {
    @Test fun dnsMatchesOnlyDomainOrAppOnlyRoutes() {
        val uids = listOf(10001)
        val empty = parseRouteCriteria("", "24h")
        assertEquals(uids, RuleEntity().dnsMatch(empty, uids).user_id)
        for (rule in listOf(RuleEntity(ip = "10.0.0.0/8"), RuleEntity(port = "443"),
                RuleEntity(ip = "https://example.org/ips.srs"), RuleEntity(protocol = "tls"))) {
            assertTrue(rule.dnsMatch(empty, uids).checkEmpty())
        }
        val rule = RuleEntity(domains = "geosite:cn\nhttps://example.org/list.json?q=a,b", ip = "geoip:cn")
        val criteria = parseRouteCriteria(rule.domains, "12h")
        val remote = criteria.remoteSets.single()
        assertEquals("source", remote.format)
        assertEquals("12h", remote.update_interval)
        assertEquals("https://example.org/list.json?q=a,b", remote.url)
        val dns = rule.dnsMatch(criteria, uids)
        assertEquals(listOf("geosite:cn", remote.tag), dns.rule_set)
        assertEquals(uids, dns.user_id)
        val route = SingBoxOptions.Rule_DefaultOptions()
        route.makeSingBoxRule(criteria.entries, false)
        route.makeSingBoxRule(listOf("geoip:cn"), true)
        assertEquals(listOf("geosite:cn", "geoip:cn"), route.rule_set)
        assertEquals("binary", parseRouteCriteria("https://example.org/ip.srs", "24h").remoteSets.single().format)
    }

    @Test fun wireGuardKeepsInterfaceAndAllPeersAcrossStorage() {
        val proxy = mapOf("name" to "example", "private-key" to "interface", "ip" to "10.0.0.2",
            "ipv6" to "fd00::2", "mtu" to 1320, "peers" to listOf(
                mapOf("server" to "first.example", "port" to 1234, "public-key" to "one",
                    "allowed-ips" to listOf("10.1.0.0/16")),
                mapOf("server" to "second.example", "port" to 5678, "public-key" to "two",
                    "allowed-ips" to listOf("fd01::/64"), "persistent-keepalive" to 25)))
        val endpoint = buildSingBoxEndpointWireguardBean(parseClashWireGuard(proxy).clone())
        assertEquals("interface", endpoint.private_key)
        assertEquals(1320, endpoint.mtu.toInt())
        assertEquals(listOf("10.0.0.2/32", "fd00::2/128"), endpoint.address)
        assertEquals(listOf("first.example", "second.example"), endpoint.peers.map { it.address })
        assertEquals(listOf("10.1.0.0/16"), endpoint.peers[0].allowed_ips)
        assertEquals(listOf("fd01::/64"), endpoint.peers[1].allowed_ips)
        assertEquals(25, endpoint.peers[1].persistent_keepalive_interval.toInt())
    }

    @Test fun legacySubscriptionAndSharedFilterRoundTrip() {
        val legacy = ByteBufferOutput(256)
        legacy.writeInt(1)
        legacy.writeInt(0)
        legacy.writeString("")
        repeat(3) { legacy.writeBoolean(false) }
        legacy.writeString("")
        legacy.writeBoolean(false)
        legacy.writeInt(1440)
        legacy.writeInt(0)
        legacy.writeString("")
        val sub = SubscriptionBean()
        sub.deserializeFromBuffer(ByteBufferInput(legacy.toBytes()))
        sub.initializeDefaultValues()
        assertEquals(0, sub.filterMode.toInt())
        assertEquals("", sub.filterRegex)
        sub.filterMode = 2
        sub.filterRegex = "expired"
        val shared = ByteBufferOutput(256)
        sub.serializeForShare(shared)
        val imported = SubscriptionBean()
        imported.deserializeFromShare(ByteBufferInput(shared.toBytes()))
        assertEquals(sub.filterMode, imported.filterMode)
        assertEquals(sub.filterRegex, imported.filterRegex)
    }
}
