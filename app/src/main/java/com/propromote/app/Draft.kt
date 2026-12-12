package com.propromote.app

import org.json.JSONArray
import org.json.JSONObject

internal data class Draft(
    val input: String = "", val parts: List<String> = emptyList(),
    val selected: Set<Int> = emptySet(), val instruction: String = "",
    val id: String? = null, val version: Int = 0, val redo: List<Int> = emptyList(),
    val result: Boolean = false,
    val canUndo: Boolean = result && version > 0,
    val tokens: Int? = null,
    val previousTokens: Int? = null
) {
    fun json(): String = JSONObject().put("input",input).put("parts",JSONArray(parts))
        .put("selected",JSONArray(selected.toList())).put("instruction",instruction)
        .put("id",id).put("version",version).put("redo",JSONArray(redo))
        .put("result",result).put("canUndo",canUndo)
        .put("tokens",tokens).put("previousTokens",previousTokens).toString()

    fun restored(parent: Int, text: List<String>): Draft {
        require(canUndo && parent in 0 until version)
        return Draft(input,text,id = id,version = parent,result = true,canUndo = false,tokens = previousTokens)
    }

    companion object {
        fun read(raw: String): Draft {
            val o = JSONObject(raw)
            fun ints(key: String): List<Int> {
                val a = o.getJSONArray(key)
                return List(a.length()) { a.getInt(it) }
            }
            val parts = decode(o.getJSONArray("parts").toString())
            val version = o.getInt("version")
            val result = o.getBoolean("result")
            return Draft(o.getString("input"),parts,ints("selected").filter { it in parts.indices }.toSet(),
                o.getString("instruction"),o.opt("id") as? String,version,ints("redo"),result,
                o.optBoolean("canUndo",result && version > 0),
                o.opt("tokens") as? Int,o.opt("previousTokens") as? Int)
        }
    }
}
