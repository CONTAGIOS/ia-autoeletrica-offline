package io.github.contagios.iaauto

/** Gerador de JSON mínimo, sem dependências, para exportar os resultados dos testes. */
object Json {
  fun str(s: String?): String {
    if (s == null) return "null"
    val sb = StringBuilder(s.length + 2).append('"')
    for (c in s) {
      when (c) {
        '"' -> sb.append("\\\"")
        '\\' -> sb.append("\\\\")
        '\n' -> sb.append("\\n")
        '\r' -> sb.append("\\r")
        '\t' -> sb.append("\\t")
        '\b' -> sb.append("\\b")
        '\u000C' -> sb.append("\\f")
        else -> if (c < ' ') sb.append(String.format("\\u%04x", c.code)) else sb.append(c)
      }
    }
    return sb.append('"').toString()
  }

  fun value(v: Any?): String = when (v) {
    null -> "null"
    is String -> str(v)
    is Boolean -> v.toString()
    is Int, is Long -> v.toString()
    is Float -> if (v.isFinite()) v.toString() else "null"
    is Double -> if (v.isFinite()) v.toString() else "null"
    is Map<*, *> -> obj(v.entries.associate { it.key.toString() to it.value })
    is List<*> -> v.joinToString(",", "[", "]") { value(it) }
    else -> str(v.toString())
  }

  fun obj(fields: Map<String, Any?>): String =
    fields.entries.joinToString(",", "{", "}") { str(it.key) + ":" + value(it.value) }
}
