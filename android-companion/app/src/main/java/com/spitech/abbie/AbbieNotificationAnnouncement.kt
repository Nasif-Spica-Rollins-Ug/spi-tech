package com.spitech.abbie

/** Announces the app name followed by the alert type, without an invented sender. */
internal object AbbieNotificationAnnouncement {
    fun senderLabel(savedContactName: String?): String =
        savedContactName?.trim()?.takeIf { it.isNotEmpty() } ?: ""

    fun compose(appName: String, savedContactName: String?, notificationType: String): String {
        val app = appName.trim().ifEmpty { "An app" }
        val type = notificationType.trim().ifEmpty { "notification" }
        return "$app. $type."
    }
}
