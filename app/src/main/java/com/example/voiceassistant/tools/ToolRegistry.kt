package com.example.voiceassistant.tools

import com.example.voiceassistant.ai.FunctionDeclaration

data class ToolResult(val spoken: String, val autoDismiss: Boolean = false)

object ToolRegistry {

    fun declarations(): List<FunctionDeclaration> {
        return listOf(
            FunctionDeclaration(
                name = "turn_flashlight",
                description = "Turn the device flashlight or torch on or off.",
                parameters = schema(
                    mapOf("on" to mapOf("type" to "BOOLEAN")),
                    listOf("on")
                )
            ),
            FunctionDeclaration(
                name = "set_volume",
                description = "Increase or decrease the media volume. Ask the user which direction if it is not specified.",
                parameters = schema(
                    mapOf("direction" to mapOf("type" to "STRING", "enum" to listOf("up", "down"))),
                    listOf("direction")
                )
            ),
            FunctionDeclaration(
                name = "set_brightness",
                description = "Increase or decrease the screen brightness.",
                parameters = schema(
                    mapOf("direction" to mapOf("type" to "STRING", "enum" to listOf("up", "down"))),
                    listOf("direction")
                )
            ),
            FunctionDeclaration(
                name = "open_wifi",
                description = "Open the Wi-Fi settings screen.",
                parameters = null
            ),
            FunctionDeclaration(
                name = "open_bluetooth",
                description = "Open the Bluetooth settings screen.",
                parameters = null
            ),
            FunctionDeclaration(
                name = "open_app",
                description = "Open an installed application such as camera, gallery, youtube, maps, calculator, settings, or any other installed app by name.",
                parameters = schema(
                    mapOf("app_name" to mapOf("type" to "STRING")),
                    listOf("app_name")
                )
            ),
            FunctionDeclaration(
                name = "call_contact",
                description = "Place a phone call to a contact by name or to a phone number.",
                parameters = schema(
                    mapOf("contact_name" to mapOf("type" to "STRING")),
                    listOf("contact_name")
                )
            ),
            FunctionDeclaration(
                name = "redial",
                description = "Call the last dialed number.",
                parameters = null
            ),
            FunctionDeclaration(
                name = "get_current_time",
                description = "Get the current time of day.",
                parameters = null
            ),
            FunctionDeclaration(
                name = "get_today_date",
                description = "Get today's date.",
                parameters = null
            )
        )
    }

    private fun schema(properties: Map<String, Any?>, required: List<String>): Map<String, Any?> {
        return mapOf("type" to "OBJECT", "properties" to properties, "required" to required)
    }
}