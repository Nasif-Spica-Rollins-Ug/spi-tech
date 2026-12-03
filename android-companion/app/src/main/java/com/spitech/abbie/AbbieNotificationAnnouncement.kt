package com.spitech.abbie

/** Builds spoken notification identity announcements without exposing message previews. */
internal object AbbieNotificationAnnouncement {
    fun senderLabel(savedContactName: String?): String =
        savedContactName?.trim()?.takeIf { it.isNotEmpty() } ?: "Unknown notification"

    fun compose(appName: String, savedContactName: String?, notificationType: String): String {
        val app = appName.trim().ifEmpty { "Unknown app" }
        val sender = savedContactName?.trim()?.takeIf { it.isNotEmpty() }
        if (sender == null) return "$app. Unknown notification."
        val type = notificationType.trim().ifEmpty { "notification" }
        return "$app. From $sender. $type."
    }
}
