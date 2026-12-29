package com.cctomato.tv.server

import java.net.Inet4Address
import java.net.NetworkInterface

/** 获取本机局域网 IPv4（优先私有网段） */
object LanAddress {
    fun firstIpv4(): String {
        try {
            val candidates = ArrayList<Pair<Int, String>>()
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return "127.0.0.1"
            for (iface in interfaces) {
                if (!iface.isUp || iface.isLoopback) continue
                for (addr in iface.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val host = addr.hostAddress ?: continue
                        val score = when {
                            host.startsWith("192.168.") -> 0
                            host.startsWith("10.") -> 1
                            host.startsWith("172.") -> 2
                            else -> 3
                        }
                        candidates.add(score to host)
                    }
                }
            }
            candidates.sortBy { it.first }
            return candidates.firstOrNull()?.second ?: "127.0.0.1"
        } catch (err: Exception) {
            return "127.0.0.1"
        }
    }
}
