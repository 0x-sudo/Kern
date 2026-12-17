package org.json

// Replay.java uses JSON in APK mode only. The host comparison uses its TSV gate path.
@Suppress("UNUSED_PARAMETER")
class JSONObject(source: String) {
    init { error("Use Replay --gate") }
    fun keys(): Iterator<String> = error("Use Replay --gate")
    fun getString(key: String): String = error("Use Replay --gate")
    fun getDouble(key: String): Double = error("Use Replay --gate")
    fun getJSONObject(key: String): JSONObject = error("Use Replay --gate")
    fun optJSONObject(key: String): JSONObject? = error("Use Replay --gate")
    fun getJSONArray(key: String): JSONArray = error("Use Replay --gate")
    fun optJSONArray(key: String): JSONArray? = error("Use Replay --gate")
    fun optString(key: String, fallback: String): String = error("Use Replay --gate")
}

@Suppress("UNUSED_PARAMETER")
class JSONArray {
    fun length(): Int = error("Use Replay --gate")
    fun getInt(index: Int): Int = error("Use Replay --gate")
    fun getDouble(index: Int): Double = error("Use Replay --gate")
    fun getJSONArray(index: Int): JSONArray = error("Use Replay --gate")
}
