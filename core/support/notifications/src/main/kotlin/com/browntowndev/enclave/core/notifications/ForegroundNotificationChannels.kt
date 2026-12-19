package com.browntowndev.enclave.core.notifications

import android.app.NotificationChannel
import android.app.NotificationManager

/**
 * Shared foreground notification channel creation for every Enclave service
 * (ENC-792): chat inference, CAC session progress, Council pipeline,
 * multimedia generation, downloads, sync, and profile analysis previously
 * each hand-rolled the same [NotificationChannel] construction. Channel ids,
 * names, importance, descriptions, and badge flags stay per-service in the
 * specs; only the creation mechanics live here so they cannot drift.
 *
 * This lives in `:core:support:notifications`, a low-level Android module
 * below both the feature service modules and `:core:infrastructure:data`,
 * so infrastructure workers can adopt it without depending on the Compose
 * presentation layer.
 *
 * No API-level gate: notification channels exist since API 26 and the app's
 * minSdk is 34, so the legacy `SDK_INT >= O` checks were always true.
 */
object ForegroundNotificationChannels {
    /**
     * One foreground-service notification channel to create.
     *
     * A null [description] or [showBadge] leaves the platform default
     * untouched, so callers that never set those fields keep their exact
     * prior behavior.
     */
    data class Spec(
        val id: String,
        val name: String,
        val importance: Int,
        val description: String? = null,
        val showBadge: Boolean? = null,
    )

    fun create(
        manager: NotificationManager,
        specs: List<Spec>,
    ) {
        specs.forEach { spec ->
            val channel =
                NotificationChannel(spec.id, spec.name, spec.importance).apply {
                    spec.description?.let { description = it }
                    spec.showBadge?.let { setShowBadge(it) }
                }
            manager.createNotificationChannel(channel)
        }
    }

    fun create(
        manager: NotificationManager,
        vararg specs: Spec,
    ) = create(manager, specs.toList())
}
