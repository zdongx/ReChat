package com.specktest.chat.domain.tools

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject

class ToolArgumentValidationException(message: String) : Exception(message)

object ToolArgumentValidator {
    fun parseAndValidate(rawArgumentsJson: String, definition: ToolDefinition): JsonObject =
        parseAndValidate(rawArgumentsJson, definition.parameters)

    fun parseAndValidate(rawArgumentsJson: String, schema: JsonObject): JsonObject {
        if (rawArgumentsJson.length > ToolLimits.MAX_TOOL_ARGUMENT_CHARS) {
            throw ToolArgumentValidationException("参数过长")
        }
        val args = if (rawArgumentsJson.isBlank()) {
            JsonObject(emptyMap())
        } else {
            val element = try {
                kotlinx.serialization.json.Json.parseToJsonElement(rawArgumentsJson)
            } catch (_: Exception) {
                throw ToolArgumentValidationException("参数不是合法 JSON")
            }
            element as? JsonObject
                ?: throw ToolArgumentValidationException("参数必须是 JSON 对象")
        }
        validateObject(args, schema)
        return args
    }

    private fun validateObject(args: JsonObject, schema: JsonObject) {
        val properties = schema["properties"] as? JsonObject
        val required = (schema["required"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
            .orEmpty()
        required.forEach { name ->
            if (!args.containsKey(name)) {
                throw ToolArgumentValidationException("缺少必填参数: $name")
            }
        }
        val additionalAllowed = (schema["additionalProperties"] as? JsonPrimitive)
            ?.booleanOrNull != false
        args.forEach { (name, value) ->
            val propertySchema = properties?.get(name) as? JsonObject
            if (propertySchema == null) {
                if (!additionalAllowed) {
                    throw ToolArgumentValidationException("不支持的参数: $name")
                }
            } else {
                validateValue(name, value, propertySchema)
            }
        }
    }

    private fun validateValue(name: String, value: JsonElement, schema: JsonObject) {
        val expectedType = (schema["type"] as? JsonPrimitive)?.contentOrNull
        when (expectedType) {
            "string" -> {
                val primitive = value as? JsonPrimitive
                if (primitive == null || !primitive.isString) {
                    throw ToolArgumentValidationException("参数 $name 类型错误")
                }
                val content = primitive.content
                val minLength = (schema["minLength"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
                val maxLength = (schema["maxLength"] as? JsonPrimitive)?.contentOrNull?.toIntOrNull()
                if (minLength != null && content.length < minLength) {
                    throw ToolArgumentValidationException("参数 $name 过短")
                }
                if (maxLength != null && content.length > maxLength) {
                    throw ToolArgumentValidationException("参数 $name 过长")
                }
            }

            "integer" -> {
                val primitive = value as? JsonPrimitive
                val number = primitive?.takeIf { !it.isString }?.contentOrNull?.toLongOrNull()
                    ?: throw ToolArgumentValidationException("参数 $name 类型错误")
                val minimum = (schema["minimum"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
                val maximum = (schema["maximum"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()
                if (minimum != null && number < minimum) {
                    throw ToolArgumentValidationException("参数 $name 小于最小值")
                }
                if (maximum != null && number > maximum) {
                    throw ToolArgumentValidationException("参数 $name 超过最大值")
                }
            }

            "number" -> {
                val primitive = value as? JsonPrimitive
                val number = primitive?.takeIf { !it.isString }?.doubleOrNull
                    ?: throw ToolArgumentValidationException("参数 $name 类型错误")
                val minimum = (schema["minimum"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()
                val maximum = (schema["maximum"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()
                if (minimum != null && number < minimum) {
                    throw ToolArgumentValidationException("参数 $name 小于最小值")
                }
                if (maximum != null && number > maximum) {
                    throw ToolArgumentValidationException("参数 $name 超过最大值")
                }
            }

            "boolean" -> {
                val primitive = value as? JsonPrimitive
                if (primitive == null || primitive.isString || primitive.booleanOrNull == null) {
                    throw ToolArgumentValidationException("参数 $name 类型错误")
                }
            }

            "object" -> {
                if (value !is JsonObject) {
                    throw ToolArgumentValidationException("参数 $name 类型错误")
                }
            }

            "array" -> {
                if (value !is JsonArray) {
                    throw ToolArgumentValidationException("参数 $name 类型错误")
                }
            }
        }
    }
}
