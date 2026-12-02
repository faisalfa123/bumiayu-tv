package com.bumiayu.tvlauncher.model

import org.json.JSONArray
import org.json.JSONObject

enum class SignalStatus {
    GREY, GREEN, YELLOW, RED;

    companion object {
        fun fromString(raw: String?): SignalStatus = when (raw?.uppercase()) {
            "GREEN" -> GREEN
            "YELLOW" -> YELLOW
            "RED" -> RED
            else -> GREY
        }
    }
}

data class StreamSource(
    val url: String,
    val format: String = "hls",
    val userAgent: String? = null,
    val referer: String? = null,
    val origin: String? = null,
    val clearKeyId: String? = null,
    val clearKeyValue: String? = null,
    val useLocalRelay: Boolean = false
)

data class Channel(
    val id: String,
    val number: Int,
    val name: String,
    val category: String,
    val groupTitle: String,
    val logoKey: String,
    val isFixedTop10: Boolean,
    val isAdult: Boolean,
    val sources: List<StreamSource>,
    var status: SignalStatus = SignalStatus.GREY,
    var activeServerIdx: Int = 0
) {
    companion object {
        fun parseList(jsonStr: String): List<Channel> {
            val out = mutableListOf<Channel>()
            if (jsonStr.isBlank()) return out
            val arr = JSONArray(jsonStr)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val srcArr = obj.optJSONArray("sources") ?: JSONArray()
                val sources = mutableListOf<StreamSource>()
                for (j in 0 until srcArr.length()) {
                    val s = srcArr.optJSONObject(j) ?: continue
                    val u = s.optString("url")
                    if (u.isNotBlank()) {
                        sources.add(
                            StreamSource(
                                url = u,
                                format = s.optString("format", "hls"),
                                userAgent = s.optString("userAgent").takeIf { it.isNotBlank() },
                                referer = s.optString("referer").takeIf { it.isNotBlank() },
                                origin = s.optString("origin").takeIf { it.isNotBlank() },
                                clearKeyId = s.optString("clearKeyId").takeIf { it.isNotBlank() },
                                clearKeyValue = s.optString("clearKeyValue").takeIf { it.isNotBlank() },
                                useLocalRelay = s.optBoolean("useLocalRelay", false)
                            )
                        )
                    }
                }
                out.add(
                    Channel(
                        id = obj.optString("id"),
                        number = obj.optInt("number", i + 1),
                        name = obj.optString("name"),
                        category = obj.optString("category", "nasional"),
                        groupTitle = obj.optString("groupTitle", ""),
                        logoKey = obj.optString("logoKey", ""),
                        isFixedTop10 = obj.optBoolean("isFixedTop10", false),
                        isAdult = obj.optBoolean("isAdult", false),
                        sources = sources,
                        status = SignalStatus.fromString(obj.optString("status", "GREY")),
                        activeServerIdx = obj.optInt("activeServerIdx", 0)
                    )
                )
            }
            return out
        }

        fun toJsonString(list: List<Channel>): String {
            val arr = JSONArray()
            for (ch in list) {
                val o = JSONObject()
                o.put("id", ch.id)
                o.put("number", ch.number)
                o.put("name", ch.name)
                o.put("category", ch.category)
                o.put("groupTitle", ch.groupTitle)
                o.put("logoKey", ch.logoKey)
                o.put("isFixedTop10", ch.isFixedTop10)
                o.put("isAdult", ch.isAdult)
                o.put("status", ch.status.name)
                o.put("activeServerIdx", ch.activeServerIdx)
                val sArr = JSONArray()
                for (s in ch.sources) {
                    val so = JSONObject()
                    so.put("url", s.url)
                    so.put("format", s.format)
                    s.userAgent?.let { so.put("userAgent", it) }
                    s.referer?.let { so.put("referer", it) }
                    s.origin?.let { so.put("origin", it) }
                    s.clearKeyId?.let { so.put("clearKeyId", it) }
                    s.clearKeyValue?.let { so.put("clearKeyValue", it) }
                    if (s.useLocalRelay) so.put("useLocalRelay", true)
                    sArr.put(so)
                }
                o.put("sources", sArr)
                arr.put(o)
            }
            return arr.toString()
        }
    }
}
