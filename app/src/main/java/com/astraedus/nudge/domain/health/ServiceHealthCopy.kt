package com.astraedus.nudge.domain.health

import com.astraedus.nudge.R
import com.astraedus.nudge.domain.text.UiText
import com.astraedus.nudge.domain.text.text

/**
 * The words of the ongoing status notification, exactly as they are on the user's screen: the
 * resolved [title] and [body], in whatever language the phone is in. [StatusNotificationGate]
 * fingerprints this, because "did anything the user can see change" is a question about the
 * resolved words (a language switch changes them with no change of [ServiceHealth]).
 */
data class ServiceHealthCopy(val title: String, val body: String)

/**
 * The one place a [ServiceHealth] becomes words the user reads, named as string resources.
 *
 * Separate from the notification code because the defect this subsystem exists to fix was a
 * *sentence* ("Nudge is active" while Nudge was not active), not a mechanism, and a sentence that
 * lives inside an Android class is a sentence no JVM test can read. Every state is spelled out here
 * with no `else` branch, so adding a state to [ServiceHealth] fails to compile rather than falling
 * into a default that says the reassuring thing.
 */
data class ServiceHealthText(val title: UiText, val body: UiText) {

    /** The words on screen, with [resolve] turning each [UiText] into the phone's language. */
    fun onScreen(resolve: (UiText) -> String): ServiceHealthCopy =
        ServiceHealthCopy(title = resolve(title), body = resolve(body))
}

/**
 * Copy for the ongoing foreground-service notification.
 *
 * [ServiceHealth.DISABLED] has copy even though the service stops itself in that state: the value
 * has to exist for the exhaustiveness test to mean anything, and a stop is not instantaneous.
 */
fun ServiceHealth.notificationCopy(): ServiceHealthText = when (this) {
    ServiceHealth.DISABLED -> ServiceHealthText(
        title = text(R.string.health_notif_off_title),
        body = text(R.string.health_notif_off_body)
    )
    ServiceHealth.PERMISSION_MISSING -> ServiceHealthText(
        title = text(R.string.health_notif_not_blocking_title),
        body = text(R.string.health_notif_permission_missing_body)
    )
    ServiceHealth.STOPPED_BY_SYSTEM -> ServiceHealthText(
        title = text(R.string.health_notif_not_blocking_title),
        body = text(R.string.health_notif_stopped_body)
    )
    ServiceHealth.ACTIVE -> ServiceHealthText(
        title = text(R.string.health_notif_active_title),
        body = text(R.string.health_notif_active_body)
    )
}
