package app.storm.core

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.security.SecureRandom
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** PocketBase's default id pattern is 15 chars of [a-z0-9]. Made on the device so records can be created offline. */
object StormId {
    private const val ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789"
    private val random = SecureRandom()
    fun make(): String = buildString { repeat(15) { append(ALPHABET[random.nextInt(ALPHABET.length)]) } }
}

/** PocketBase writes "2026-12-07 22:19:33.123Z". Hub's web app sometimes wrote ISO strings with a "T"; both parse. */
object PbDate {
    private val out = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC)

    fun parse(raw: String?): Instant? {
        if (raw.isNullOrBlank()) return null
        return runCatching { Instant.parse(raw.trim().replace(' ', 'T')) }.getOrNull()
    }

    fun format(instant: Instant?): String = instant?.let { out.format(it) } ?: ""
}

// Small accessors over PocketBase JSON. Missing, null and wrong-typed values read as empty.
fun JsonObject.str(key: String): String = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: ""
fun JsonObject.optStr(key: String): String? = str(key).ifEmpty { null }
fun JsonObject.bool(key: String): Boolean = (this[key] as? JsonPrimitive)?.booleanOrNull ?: false
fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull
fun JsonObject.date(key: String): Instant? = PbDate.parse(optStr(key))
fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray

fun JsonElement.asStringOrNull(): String? = (this as? JsonPrimitive)?.contentOrNull

/** Shallow merge: keys in [changes] replace keys in this object. */
operator fun JsonObject.plus(changes: JsonObject): JsonObject = JsonObject(LinkedHashMap(this).apply { putAll(changes) })

fun jsonOf(vararg pairs: Pair<String, Any?>): JsonObject = JsonObject(pairs.associate { (k, v) -> k to v.toJson() })

fun Any?.toJson(): JsonElement = when (this) {
    null -> JsonNull
    is JsonElement -> this
    is String -> JsonPrimitive(this)
    is Number -> JsonPrimitive(this)
    is Boolean -> JsonPrimitive(this)
    is Instant -> JsonPrimitive(PbDate.format(this))
    is Map<*, *> -> JsonObject(entries.associate { (k, v) -> k.toString() to v.toJson() })
    is Iterable<*> -> JsonArray(map { it.toJson() })
    else -> JsonPrimitive(toString())
}
