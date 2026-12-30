package com.nawody.vpn.engines.xray

import org.json.JSONArray
import org.json.JSONObject

object XraySocksTunConfig {

    fun build(tunFd: Int, outboundInterface: String, socksPort: Int, dnsPort: Int, mtu: Int): String {
        val root = JSONObject()
        root.put("log", JSONObject().put("loglevel", "warning"))

        root.put("inbounds", JSONArray().put(JSONObject()
            .put("tag", "tun")
            .put("protocol", "tun")
            .put("settings", JSONObject().put("mtu", mtu))
            .put("sniffing", JSONObject()
                .put("enabled", true)
                .put("destOverride", JSONArray().put("http").put("tls"))
                .put("routeOnly", true))))

        root.put("outbounds", JSONArray()
            .put(JSONObject()
                .put("tag", "tunnel")
                .put("protocol", "socks")
                .put("settings", JSONObject().put("servers", JSONArray().put(
                    JSONObject().put("address", "127.0.0.1").put("port", socksPort)))))
            .put(JSONObject()
                .put("tag", "dns-relay")
                .put("protocol", "dokodemo-door")
                .put("settings", JSONObject()
                    .put("address", "127.0.0.1")
                    .put("port", dnsPort)
                    .put("network", "udp")
                    .put("followRedirect", false)))
            .put(JSONObject().put("tag", "block", .put("protocol", "blackhole") as JSONObject)))

        root.put("routing", JSONObject()
            .put("domainStrategy", "AsIs")
            .put("rules", JSONArray()
                .put(JSONObject().put("type", "field")
                    .put("inboundTag", JSONArray().put("tun"))
                    .put("port", 53)
                    .put("outboundTag", "dns-relay"))
                .put(JSONObject().put("type", "field")
                    .put("inboundTag", JSONArray().put("tun"))
                    .put("network", "udp")
                    .put("outboundTag", "block"))))

        root.put("env", JSONObject()
            .put("xray.tun.fd", tunFd)
            .put("xray.tun.autoOutboundsInterface", outboundInterface))

        return root.toString()
    }
}
