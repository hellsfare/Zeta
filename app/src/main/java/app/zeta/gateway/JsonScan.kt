package app.zeta.gateway

/**
 * Allocation-light scanner for top-level JSON object fields. The user READY payload can be several
 * megabytes; we only need a handful of fields, so we avoid building a full JSONObject tree for it.
 */
object JsonScan {
    /** Returns key -> [start, endExclusive) of the raw value, for keys directly inside the object at [from]. */
    fun fields(s: String, from: Int = s.indexOf('{'), until: Int = s.length): Map<String, IntRange> {
        val out = HashMap<String, IntRange>()
        if (from < 0 || from >= until || s[from] != '{') return out
        var i = skipWs(s, from + 1, until)
        while (i < until && s[i] != '}') {
            if (s[i] != '"') return out
            val keyEnd = skipString(s, i, until)
            val key = s.substring(i + 1, keyEnd - 1)
            i = skipWs(s, keyEnd, until)
            if (i >= until || s[i] != ':') return out
            i = skipWs(s, i + 1, until)
            val vStart = i
            val vEnd = skipValue(s, i, until)
            out[key] = vStart until vEnd
            i = skipWs(s, vEnd, until)
            if (i < until && s[i] == ',') i = skipWs(s, i + 1, until)
        }
        return out
    }

    fun raw(s: String, r: IntRange?): String? = r?.let { s.substring(it.first, it.last + 1) }

    fun unquote(raw: String?): String? {
        if (raw == null || raw == "null") return null
        if (raw.length >= 2 && raw[0] == '"') {
            return org.json.JSONTokener(raw).nextValue() as? String
        }
        return raw
    }

    private fun skipWs(s: String, start: Int, until: Int): Int {
        var i = start
        while (i < until && s[i].isWhitespace()) i++
        return i
    }

    private fun skipString(s: String, start: Int, until: Int): Int {
        var i = start + 1
        while (i < until) {
            when (s[i]) {
                '\\' -> i += 2
                '"' -> return i + 1
                else -> i++
            }
        }
        return until
    }

    private fun skipValue(s: String, start: Int, until: Int): Int {
        if (start >= until) return until
        return when (s[start]) {
            '"' -> skipString(s, start, until)
            '{', '[' -> {
                var depth = 0
                var i = start
                while (i < until) {
                    when (s[i]) {
                        '"' -> { i = skipString(s, i, until); continue }
                        '{', '[' -> depth++
                        '}', ']' -> { depth--; if (depth == 0) return i + 1 }
                    }
                    i++
                }
                until
            }
            else -> {
                var i = start
                while (i < until && s[i] != ',' && s[i] != '}' && s[i] != ']' && !s[i].isWhitespace()) i++
                i
            }
        }
    }
}
