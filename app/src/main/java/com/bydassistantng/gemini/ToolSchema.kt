package com.bydassistantng.gemini

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * Converts the app's internal Gemini-flavoured [GeminiSchema] into the standard JSON Schema Object used by
 * OpenAI function tools and by Doubao's Function Calling tools (lower-case type names, standard `properties`/`required`).
 */
internal fun GeminiSchema.toJsonSchema(): JsonObject = buildJsonObject {
    put("type", type.lowercase())
    description?.let { put("description", it) }
    enum?.let { values -> put("enum", JsonArray(values.map { JsonPrimitive(it) })) }
    properties?.let { props ->
        put("properties", JsonObject(props.mapValues { (_, value) -> value.toJsonSchema() }))
    }
    required?.let { names -> put("required", JsonArray(names.map { JsonPrimitive(it) })) }
}
