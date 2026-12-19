package com.example.updater

sealed interface JsonValue {
  data class Obj(val entries: Map<String, JsonValue>) : JsonValue
  data class Arr(val items: List<JsonValue>) : JsonValue
  data class Str(val value: String) : JsonValue
  data class Num(val raw: String) : JsonValue {
    fun toLongOrNull(): Long? = raw.toLongOrNull() ?: raw.toDoubleOrNull()?.toLong()
    fun toDoubleOrNull(): Double? = raw.toDoubleOrNull()
  }
  data class Bool(val value: Boolean) : JsonValue
  data object Null : JsonValue
}

fun JsonValue.asObjectOrNull(): Map<String, JsonValue>? = (this as? JsonValue.Obj)?.entries

fun JsonValue.asArrayOrNull(): List<JsonValue>? = (this as? JsonValue.Arr)?.items

fun JsonValue.asStringOrNull(): String? = (this as? JsonValue.Str)?.value

fun JsonValue.asBooleanOrNull(): Boolean? = (this as? JsonValue.Bool)?.value

fun JsonValue.asLongOrNull(): Long? = (this as? JsonValue.Num)?.toLongOrNull()

/**
 * Pure Kotlin RFC 8259 JSON parser (no org.json / Android SDK dependencies).
 */
class PureJsonParser private constructor(private val source: String) {
  private var index: Int = 0
  private val length: Int = source.length

  companion object {
    private const val MAX_DEPTH = 64

    fun parse(jsonText: String): JsonValue {
      val parser = PureJsonParser(jsonText)
      parser.skipWhitespace()
      val value = parser.parseValue(depth = 0)
      parser.skipWhitespace()
      if (parser.index < parser.length) {
        throw IllegalArgumentException("Caracteres inesperados en JSON en la posición ${parser.index}.")
      }
      return value
    }
  }

  private fun parseValue(depth: Int): JsonValue {
    if (depth > MAX_DEPTH) {
      throw IllegalArgumentException("JSON demasiado anidado.")
    }
    skipWhitespace()
    if (index >= length) {
      throw IllegalArgumentException("Fin inesperado del JSON.")
    }
    return when (val ch = source[index]) {
      '{' -> parseObject(depth + 1)
      '[' -> parseArray(depth + 1)
      '"' -> JsonValue.Str(parseString())
      't' -> parseLiteral("true", JsonValue.Bool(true))
      'f' -> parseLiteral("false", JsonValue.Bool(false))
      'n' -> parseLiteral("null", JsonValue.Null)
      '-', in '0'..'9' -> parseNumber()
      else -> throw IllegalArgumentException("Token inesperado '$ch' en posición $index.")
    }
  }

  private fun parseObject(depth: Int): JsonValue.Obj {
    expect('{')
    skipWhitespace()
    val map = LinkedHashMap<String, JsonValue>()
    if (peek() == '}') {
      index++
      return JsonValue.Obj(map)
    }
    while (true) {
      skipWhitespace()
      if (peek() != '"') {
        throw IllegalArgumentException("Se esperaba una clave de texto en posición $index.")
      }
      val key = parseString()
      skipWhitespace()
      expect(':')
      val value = parseValue(depth)
      map[key] = value
      skipWhitespace()
      when (peek()) {
        ',' -> index++
        '}' -> {
          index++
          return JsonValue.Obj(map)
        }
        else -> throw IllegalArgumentException("Se esperaba ',' o '}' en posición $index.")
      }
    }
  }

  private fun parseArray(depth: Int): JsonValue.Arr {
    expect('[')
    skipWhitespace()
    val items = ArrayList<JsonValue>()
    if (peek() == ']') {
      index++
      return JsonValue.Arr(items)
    }
    while (true) {
      val value = parseValue(depth)
      items.add(value)
      skipWhitespace()
      when (peek()) {
        ',' -> index++
        ']' -> {
          index++
          return JsonValue.Arr(items)
        }
        else -> throw IllegalArgumentException("Se esperaba ',' o ']' en posición $index.")
      }
    }
  }

  private fun parseString(): String {
    expect('"')
    val sb = StringBuilder()
    while (index < length) {
      val ch = source[index++]
      when {
        ch == '"' -> return sb.toString()
        ch == '\\' -> sb.append(parseEscape())
        ch.code < 0x20 -> throw IllegalArgumentException("Carácter de control sin escapar en posición ${index - 1}.")
        else -> sb.append(ch)
      }
    }
    throw IllegalArgumentException("Cadena JSON sin cerrar.")
  }

  private fun parseEscape(): Char {
    if (index >= length) {
      throw IllegalArgumentException("Secuencia de escape incompleta.")
    }
    return when (val esc = source[index++]) {
      '"' -> '"'
      '\\' -> '\\'
      '/' -> '/'
      'b' -> '\b'
      'f' -> '\u000C'
      'n' -> '\n'
      'r' -> '\r'
      't' -> '\t'
      'u' -> parseUnicodeEscape()
      else -> throw IllegalArgumentException("Escape inválido '\\$esc' en posición ${index - 1}.")
    }
  }

  private fun parseUnicodeEscape(): Char {
    if (index + 4 > length) {
      throw IllegalArgumentException("Escape unicode incompleto en posición $index.")
    }
    val hex = source.substring(index, index + 4)
    val code = hex.toIntOrNull(16)
      ?: throw IllegalArgumentException("Escape unicode inválido '\\u$hex'.")
    index += 4
    return code.toChar()
  }

  private fun parseNumber(): JsonValue.Num {
    val start = index
    if (peek() == '-') index++
    if (index >= length) throw IllegalArgumentException("Número inválido en posición $start.")
    if (source[index] == '0') {
      index++
    } else if (source[index] in '1'..'9') {
      while (index < length && source[index] in '0'..'9') index++
    } else {
      throw IllegalArgumentException("Número inválido en posición $index.")
    }
    if (peek() == '.') {
      index++
      if (index >= length || source[index] !in '0'..'9') {
        throw IllegalArgumentException("Parte fraccionaria inválida en posición $index.")
      }
      while (index < length && source[index] in '0'..'9') index++
    }
    val expChar = peek()
    if (expChar == 'e' || expChar == 'E') {
      index++
      val sign = peek()
      if (sign == '+' || sign == '-') index++
      if (index >= length || source[index] !in '0'..'9') {
        throw IllegalArgumentException("Exponente inválido en posición $index.")
      }
      while (index < length && source[index] in '0'..'9') index++
    }
    return JsonValue.Num(source.substring(start, index))
  }

  private fun parseLiteral(expected: String, result: JsonValue): JsonValue {
    if (!source.startsWith(expected, startIndex = index)) {
      throw IllegalArgumentException("Se esperaba '$expected' en posición $index.")
    }
    index += expected.length
    return result
  }

  private fun skipWhitespace() {
    while (index < length) {
      when (source[index]) {
        ' ', '\t', '\r', '\n' -> index++
        else -> return
      }
    }
  }

  private fun expect(ch: Char) {
    if (index >= length || source[index] != ch) {
      throw IllegalArgumentException("Se esperaba '$ch' en posición $index.")
    }
    index++
  }

  private fun peek(): Char? = if (index < length) source[index] else null
}
