package com.spitech.abbie

/** Announces app name and alert type only; never reads sender identity or message previews. */
internal object AbbieNotificationAnnouncement {
    fun compose(appName: String, notificationType: String): String {
        val app = appName.trim().ifEmpty { "An app" }
        val type = notificationType.trim().ifEmpty { "notification" }
        return "$app. $type."
    }
}
