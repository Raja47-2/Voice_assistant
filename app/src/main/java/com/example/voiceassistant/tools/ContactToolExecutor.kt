package com.example.voiceassistant.tools

import com.example.voiceassistant.repository.AssistantRepository

class ContactToolExecutor(
    private val repository: AssistantRepository,
    private val onDial: (String) -> Unit
) {

    suspend fun execute(name: String, args: Map<String, Any?>): ToolResult {
        return when (name) {
            "call_contact" -> callContact((args["contact_name"] as? String)?.trim().orEmpty())
            "redial" -> {
                val lastNum = repository.getLastDialedNumber()
                if (lastNum != null) {
                    onDial(lastNum)
                    ToolResult("Redialing last number.", autoDismiss = true)
                } else {
                    ToolResult("I couldn't find any recent dialed numbers.")
                }
            }
            else -> ToolResult("I don't know how to do that.")
        }
    }

    private suspend fun callContact(target: String): ToolResult {
        if (target.isEmpty()) return ToolResult("Who would you like to call?")

        val cleanNumber = target.filter { it.isDigit() || it == '+' }
        if (cleanNumber.isNotEmpty() && cleanNumber.length >= 7) {
            onDial(cleanNumber)
            return ToolResult("Calling $cleanNumber.", autoDismiss = true)
        }

        val matches = repository.searchContactsFuzzy(target)
        return when {
            matches.isEmpty() -> ToolResult("I couldn't find contact $target in your address book.")
            matches.size == 1 -> {
                val contact = matches.first()
                onDial(contact.phoneNumber)
                ToolResult("Calling ${contact.name}.", autoDismiss = true)
            }
            else -> ToolResult(
                "I found ${matches.size} contacts for $target. Please say the full name of the person you want to call."
            )
        }
    }
}