package com.example.voiceassistant.tools

import com.example.voiceassistant.repository.AssistantRepository
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class DeviceToolExecutor(private val repository: AssistantRepository) {

    suspend fun execute(name: String, args: Map<String, Any?>): ToolResult {
        return when (name) {
            "turn_flashlight" -> {
                val on = args["on"] as? Boolean
                if (on == null) {
                    ToolResult("Please specify whether to turn the flashlight on or off.")
                } else {
                    val success = repository.toggleFlashlight(on)
                    ToolResult(
                        if (success) {
                            if (on) "Flashlight turned on." else "Flashlight turned off."
                        } else {
                            "I couldn't control the flashlight."
                        }
                    )
                }
            }
            "set_volume" -> ToolResult(
                repository.adjustVolume((args["direction"] as? String) != "down"),
                autoDismiss = true
            )
            "set_brightness" -> ToolResult(
                repository.adjustBrightness((args["direction"] as? String) != "down")
            )
            "open_wifi" -> {
                val ok = repository.openWifiSettings()
                ToolResult(
                    if (ok) "Opening Wi-Fi settings." else "I couldn't open Wi-Fi settings.",
                    autoDismiss = true
                )
            }
            "open_bluetooth" -> {
                val ok = repository.openBluetoothSettings()
                ToolResult(
                    if (ok) "Opening Bluetooth settings." else "I couldn't open Bluetooth settings.",
                    autoDismiss = true
                )
            }
            "open_app" -> {
                val app = (args["app_name"] as? String)?.trim().orEmpty()
                if (app.isEmpty()) {
                    ToolResult("Please tell me which app to open.")
                } else {
                    ToolResult(repository.launchInstalledApp(app), autoDismiss = true)
                }
            }
            "get_current_time" -> ToolResult(
                "The current time is ${SimpleDateFormat("hh:mm a", Locale.getDefault()).format(Date())}."
            )
            "get_today_date" -> ToolResult(
                "Today is ${SimpleDateFormat("EEEE, MMMM dd, yyyy", Locale.getDefault()).format(Date())}."
            )
            else -> ToolResult("I don't know how to do that.")
        }
    }
}