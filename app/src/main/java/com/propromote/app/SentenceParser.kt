package com.propromote.app

import org.json.JSONArray
import org.json.JSONObject

internal class BadReply(val raw: String, reason: String = "返回的分句格式不正确") :
    IllegalArgumentException("$reason，未覆盖原文。可复制原始回复或重试。")

internal fun segments(text: String) = text.lines().filter { it.isNotBlank() }
internal fun List<String>.fullText() = joinToString("\n")

internal object SentenceParser {
    private fun array(raw: String, key: String): JSONArray {
        val clean = raw.trim().removePrefix("\uFEFF").trim()
        val start = clean.indexOf('{')
        val end = clean.lastIndexOf('}')
        if (start < 0 && clean.startsWith("[")) return JSONArray(clean)
        require(start >= 0 && end > start)
        return JSONObject(clean.substring(start, end + 1)).getJSONArray(key)
    }

    private fun string(value: Any?): String {
        require(value is String && value.isNotBlank())
        return value.trim()
    }

    fun parse(raw: String, source: List<String>, selected: Set<Int>): List<String> = try {
        if (selected.isEmpty()) {
            val items = array(raw, "sentences")
            require(items.length() > 0)
            List(items.length()) { string(items.get(it)) }
        } else {
            val edits = array(raw, "edits")
            require(edits.length() == selected.size)
            val pending = selected.toMutableSet()
            val out = source.toMutableList()
            for (i in 0 until edits.length()) {
                val change = edits.getJSONObject(i)
                val index = change.get("id")
                require(index is Int && index in source.indices && pending.remove(index))
                out[index] = string(change.get("text"))
            }
            require(pending.isEmpty())
            out
        }
    } catch (_: Exception) { throw BadReply(raw) }
}

// Only publish complete array members. The final response is validated separately.
internal class SegmentPreview(private val partial: Boolean) {
    private var inArray = false
    private var quoted = false
    private var escape = false
    private var depth = 0
    private val token = StringBuilder()
    private val header = StringBuilder()
    private val key = if (partial) "\"edits\"" else "\"sentences\""
    private val complete = mutableListOf<String>()

    fun append(delta: String): String? {
        val count = complete.size
        for (c in delta) {
            if (!inArray) {
                if (c == '[' && (header.contains(key) || header.isBlank())) inArray = true
                else if (header.length < 512) header.append(c)
                continue
            }
            if (!quoted && depth == 0 && (c == ',' || c == ']')) {
                val value = token.toString().trim()
                token.clear()
                runCatching {
                    if (partial) JSONObject(value).getString("text")
                    else JSONArray("[$value]").getString(0)
                }.getOrNull()?.takeIf { it.isNotBlank() }?.let { complete.add(it) }
                if (c == ']') break
                continue
            }
            token.append(c)
            when {
                escape -> escape = false
                quoted && c == '\\' -> escape = true
                c == '"' -> quoted = !quoted
                !quoted && c == '{' -> depth++
                !quoted && c == '}' -> depth--
            }
        }
        return if (count == complete.size) null else complete.takeLast(3).fullText().takeLast(600)
    }
}

// Reserve exact matches first so moving one line does not highlight every following line.
internal fun changedIndices(before: List<String>, after: List<String>): Set<Int> {
    if (before.isEmpty()) return emptySet()
    val remaining = before.indices.filter { before[it] != after.getOrNull(it) }
        .groupingBy { before[it] }.eachCount().toMutableMap()
    return after.indices.filterTo(mutableSetOf()) { index ->
        val line = after[index]
        if (before.getOrNull(index) == line) false else {
            val count = remaining[line] ?: 0
            if (count > 0) remaining[line] = count - 1
            count == 0
        }
    }
}

internal fun changedRanges(before: List<String>, after: List<String>): List<IntRange> {
    val changed = changedIndices(before, after)
    var offset = 0
    return buildList {
        after.forEachIndexed { i, part ->
            if (i in changed && part.isNotEmpty()) add(offset until offset + part.length)
            offset += part.length + 1 // fullText joins sentences with a newline
        }
    }
}
