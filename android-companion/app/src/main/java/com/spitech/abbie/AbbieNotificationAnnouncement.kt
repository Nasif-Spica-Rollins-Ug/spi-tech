package com.spitech.abbie

/** Builds privacy-preserving spoken notification identity announcements. */
internal object AbbieNotificationAnnouncement {
    fun senderLabel(savedContactName: String?): String =
        savedContactName?.trim()?.takeIf { it.isNotEmpty() } ?: "Unknown"

    fun compose(appName: String, savedContactName: String?, notificationType: String): String {
        val app = appName.trim().ifEmpty { "Unknown app" }
        val sender = senderLabel(savedContactName)
        val type = notificationType.trim().ifEmpty { "notification" }
        return "$app. From $sender. $type."
    }
}
