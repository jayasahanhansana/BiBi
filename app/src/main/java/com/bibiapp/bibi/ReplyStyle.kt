package com.bibiapp.bibi

enum class ReplyStyle(val displayName: String, val prompt: String) {
    FRIENDLY("Friendly", "Write a friendly, casual reply."),
    RIZZ("Rizz", "Generate a playful, flirty reply but respectful."),
    PROFESSIONAL("Professional", "Write a clean, formal and professional reply."),
    POLITE_DECLINE("Polite Decline", "Help me decline politely without hurting the person."),
    CONVERSATION_BUILDER("Conversation Builder", "Help me continue the chat."),
}