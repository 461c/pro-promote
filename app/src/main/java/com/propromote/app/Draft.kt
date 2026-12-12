package com.propromote.app

import org.json.JSONArray
import org.json.JSONObject

internal data class Draft(
    val input: String = "", val parts: List<String> = emptyList(),
    val selected: Set<Int> = emptySet(), val instruction: String = "",
    val id: String? = null, val version: Int = 0, val redo: List<Int> = emptyList(),
    val result: Boolean = false
) {
    fun json(): String = JSONObject().put("input",input).put("parts",JSONArray(parts))
        .put("selected",JSONArray(selected.toList())).put("instruction",instruction)
        .put("id",id).put("version",version).put("redo",JSONArray(redo))
        .put("result",result).toString()

    companion object {
        fun read(raw: String): Draft {
            val o = JSONObject(raw)
            fun ints(key: String): List<Int> {
                val a = o.getJSONArray(key)
                return List(a.length()) { a.getInt(it) }
            }
            val parts = decode(o.getJSONArray("parts").toString())
            return Draft(o.getString("input"),parts,ints("selected").filter { it in parts.indices }.toSet(),
                o.getString("instruction"),o.opt("id") as? String,o.getInt("version"),ints("redo"),o.getBoolean("result"))
        }
    }
}
