package com.homestream.app

import kotlinx.coroutines.*
import org.json.JSONObject
import java.net.*
import java.util.concurrent.Executors

data class DiscoveredServer(
    val name: String,
    val url: String,
    val host: String,
    val isLocal: Boolean = true,
    val serverId: String? = null
)

internal class DiscoveryDeduplicator {
    private val probedEndpoints = mutableSetOf<String>()
    private val acceptedEndpoints = mutableSetOf<String>()
    private val acceptedServerIds = mutableSetOf<String>()

    @Synchronized
    fun claimProbe(canonicalEndpoint: String): Boolean = probedEndpoints.add(canonicalEndpoint.lowercase())

    @Synchronized
    fun accept(canonicalEndpoint: String, serverId: String?): Boolean {
        val endpointKey = canonicalEndpoint.lowercase()
        val idKey = serverId?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        if (endpointKey in acceptedEndpoints) return false
        if (idKey != null && idKey in acceptedServerIds) return false
        acceptedEndpoints.add(endpointKey)
        if (idKey != null) acceptedServerIds.add(idKey)
        return true
    }
}

object NetworkDiscovery {
    private val probeDispatcher = Executors.newFixedThreadPool(48).asCoroutineDispatcher()

    internal fun canonicalHost(host: String, resolver: (String) -> String? = ::resolveIpv4): String {
        val trimmed = host.trim()
        if (trimmed.isEmpty()) return trimmed
        if (isIpv4Literal(trimmed)) return trimmed
        return resolver(trimmed)?.takeIf { it.isNotBlank() } ?: trimmed
    }

    private fun isIpv4Literal(host: String): Boolean {
        val parts = host.split('.')
        if (parts.size != 4) return false
        return parts.all { part ->
            val value = part.toIntOrNull()
            value != null && value in 0..255 && value.toString() == part
        }
    }

    private fun resolveIpv4(host: String): String? = try {
        InetAddress.getAllByName(host)
            .firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
            ?.hostAddress
    } catch (_: Exception) {
        null
    }

    fun startDiscovery(
        scope: CoroutineScope,
        onServerFound: (DiscoveredServer) -> Unit
    ): Job {
        val dedup = DiscoveryDeduplicator()
        return scope.launch(probeDispatcher) {
            // 1. Check common local hosts and default endpoints immediately, resolving aliases to their IPv4 target
            val commonHosts = listOf(
                "192.168.1.1",
                "192.168.0.1",
                "10.0.0.1",
                "homeflix.local",
                "homestream.local"
            )

            commonHosts.forEach { host ->
                launch {
                    val resolvedHost = canonicalHost(host)
                    probeServer("http://$resolvedHost:3000", resolvedHost, onServerFound, dedup)
                }
            }

            // 2. Scan the local Wi-Fi subnet (e.g. 192.168.1.x) in fast parallel batches
            val localSubnets = getLocalSubnets()
            for (subnet in localSubnets) {
                // Scan 1 to 254 in parallel batches of 32
                for (batchStart in 1..254 step 32) {
                    if (!isActive) break
                    val batchJobs = (batchStart until (batchStart + 32).coerceAtMost(255)).map { hostNum ->
                        launch {
                            val ip = "$subnet.$hostNum"
                            probeServer("http://$ip:3000", ip, onServerFound, dedup)
                        }
                    }
                    batchJobs.joinAll()
                }
            }
        }
    }

    private fun probeServer(
        url: String,
        host: String,
        onServerFound: (DiscoveredServer) -> Unit,
        dedup: DiscoveryDeduplicator,
        defaultName: String = "HomeStream Server"
    ) {
        val cleanUrl = url.trimEnd('/')
        val canonicalEndpoint = "${canonicalHost(host)}:3000"
        if (!dedup.claimProbe(canonicalEndpoint)) return

        val conn = (URL("$cleanUrl/api/mobile/v1/discovery").openConnection() as HttpURLConnection).apply {
            connectTimeout = 1200; readTimeout = 1200; requestMethod = "GET"
            setRequestProperty("Accept", "application/json")
            instanceFollowRedirects = false
        }
        try {
            if (conn.responseCode != 200) return
            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            if (!json.optString("appName").equals("HomeStream", ignoreCase = true) && json.optInt("apiVersion") != 1) return
            val serverId = json.optString("serverId").trim().ifEmpty { null }
            val server = DiscoveredServer(json.optString("appName", defaultName), cleanUrl, host, true, serverId)
            if (dedup.accept(canonicalEndpoint, serverId)) onServerFound(server)
        } catch (_: Exception) {
            // Unrelated services and unreachable addresses are ignored.
        } finally { conn.disconnect() }
    }

    private fun getLocalSubnets(): List<String> {
        val subnets = mutableListOf<String>()
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (iface.isLoopback || !iface.isUp) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val host = addr.hostAddress ?: continue
                        val parts = host.split('.')
                        if (parts.size == 4) {
                            subnets.add("${parts[0]}.${parts[1]}.${parts[2]}")
                        }
                    }
                }
            }
        } catch (_: Exception) {}
        return subnets.distinct()
    }
}
