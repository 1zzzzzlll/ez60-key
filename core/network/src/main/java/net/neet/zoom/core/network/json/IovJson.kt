package net.neet.zoom.core.network.json

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import net.neet.zoom.core.common.friendlyMessage

val IovJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
    encodeDefaults = true
}

fun JsonElement?.asObj(): JsonObject? = this as? JsonObject

fun JsonObject.str(vararg keys: String): String {
    for (key in keys) {
        val v = this[key] ?: continue
        when (v) {
            is JsonPrimitive -> return v.contentOrNull.orEmpty()
            else -> return v.toString()
        }
    }
    return ""
}

fun JsonObject.obj(key: String): JsonObject? = this[key]?.asObj()

fun JsonObject.int(key: String, default: Int = 0): Int {
    val v = this[key] ?: return default
    val p = (v as? JsonPrimitive)?.contentOrNull ?: return default
    return when {
        p.equals("true", true) -> 1
        p.equals("false", true) -> 0
        else -> p.toIntOrNull() ?: p.toFloatOrNull()?.toInt() ?: default
    }
}

fun JsonObject.deepInt(vararg keys: String, default: Int = 0): Int {
    fun walk(o: JsonObject): Int? {
        for (key in keys) {
            if (o.containsKey(key)) {
                val v = o[key]
                if (v is JsonPrimitive) {
                    val p = v.contentOrNull ?: continue
                    when {
                        p.equals("true", true) -> return 1
                        p.equals("false", true) -> return 0
                        else -> p.toIntOrNull()?.let { return it }
                            ?: p.toFloatOrNull()?.toInt()?.let { return it }
                    }
                }
            }
        }
        o.values.filterIsInstance<JsonObject>().forEach { nested ->
            walk(nested)?.let { return it }
        }
        return null
    }
    return walk(this) ?: default
}

fun JsonObject.deepDouble(vararg keys: String, default: Double = 0.0): Double {
    fun walk(o: JsonObject): Double? {
        for (key in keys) {
            if (o.containsKey(key)) {
                val v = o[key]
                if (v is JsonPrimitive) {
                    val p = v.contentOrNull ?: continue
                    p.toDoubleOrNull()?.let { return it }
                }
            }
        }
        o.values.filterIsInstance<JsonObject>().forEach { nested ->
            walk(nested)?.let { return it }
        }
        return null
    }
    return walk(this) ?: default
}

fun JsonObject.deepStr(vararg keys: String): String {
    fun walk(o: JsonObject): String? {
        for (key in keys) {
            o.str(key).takeIf { it.isNotBlank() }?.let { return it }
        }
        o.values.filterIsInstance<JsonObject>().forEach { nested ->
            walk(nested)?.let { return it }
        }
        return null
    }
    return walk(this).orEmpty()
}

fun JsonObject.intAny(vararg keys: String, default: Int = 0): Int {
    for (key in keys) {
        if (containsKey(key)) return int(key, default)
        obj(key)?.let { nested ->
            nested.intAny(default = Int.MIN_VALUE).takeIf { it != Int.MIN_VALUE }?.let { return it }
        }
    }
    return default
}

fun JsonObject.strAny(vararg keys: String): String {
    for (key in keys) {
        str(key).takeIf { it.isNotBlank() }?.let { return it }
        val nested = obj(key) ?: continue
        nested.str("address", "addr", "name", "value", "text").takeIf { it.isNotBlank() }?.let { return it }
    }
    return ""
}

fun unwrapDeep(root: JsonObject): JsonObject {
    var cur = unwrapData(root)
    listOf("carCondition", "carData", "condition", "detail", "carInfo").forEach { key ->
        cur.obj(key)?.let { nested ->
            cur = JsonObject(cur + nested)
        }
    }
    return cur
}

fun unwrapData(root: JsonObject): JsonObject {
    val data = root["data"] ?: return root
    data.asObj()?.let { return it }
    val text = (data as? JsonPrimitive)?.contentOrNull.orEmpty()
    if (text.startsWith("{")) {
        return IovJson.parseToJsonElement(text).asObj() ?: root
    }
    return root
}

fun JsonObject.dataList(): List<JsonObject> {
    val data = this["data"] ?: return emptyList()
    return when (data) {
        is JsonArray -> data.mapNotNull { it.asObj() }
        is JsonObject -> data.namedList() ?: listOf(data)
        is JsonPrimitive -> {
            val text = data.contentOrNull.orEmpty()
            when {
                text.startsWith("[") ->
                    (IovJson.parseToJsonElement(text) as? JsonArray)?.mapNotNull { it.asObj() }.orEmpty()
                text.startsWith("{") ->
                    listOfNotNull(IovJson.parseToJsonElement(text).asObj())
                else -> emptyList()
            }
        }
        else -> emptyList()
    }
}

/** `data.list` / `data.records` 这种分页壳。 */
fun JsonObject.namedList(): List<JsonObject>? {
    for (key in listOf("list", "records", "rows", "items")) {
        val raw = this[key] ?: continue
        if (raw is JsonArray) return raw.mapNotNull { it.asObj() }
    }
    return null
}

fun JsonObject.dataBool(): Boolean? {
    val data = this["data"] ?: return null
    val p = (data as? JsonPrimitive)?.contentOrNull ?: return null
    return p.equals("true", true) || p == "1"
}

fun JsonObject.dataText(): String {
    val data = this["data"] ?: return ""
    return when (data) {
        is JsonPrimitive -> data.contentOrNull.orEmpty()
        is JsonObject -> data.str("publicKeyId", "id", "publicKey")
        else -> ""
    }
}

fun JsonObject.bool(key: String): Boolean {
    val p = (this[key] as? JsonPrimitive)?.contentOrNull ?: return false
    return p.equals("true", true) || p == "1"
}

fun isOk(root: JsonObject): Boolean {
    val code = root.str("code", "status_code", "resultCode")
    val success = (root["success"] as? JsonPrimitive)?.contentOrNull
    return code == "0" || success == "true" || success == "True"
}

fun errorMessage(root: JsonObject): String =
    friendlyMessage(root.str("msg", "message", "errorMsg"), fallback = "请求失败")
