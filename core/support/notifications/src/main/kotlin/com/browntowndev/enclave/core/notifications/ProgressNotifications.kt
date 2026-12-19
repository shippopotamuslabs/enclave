package com.browntowndev.enclave.core.notifications

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat

/**
 * Shared builder for ongoing progress notifications (ENC-792).
 *
 * Council, Download, and Sync each carried a copy of the same two builder
 * chains: the framework `Notification` with `Notification.ProgressStyle`
 * on API 36+, and the `NotificationCompat` `setProgress` shape below it.
 * The shared fields (title, text, small icon, ongoing flag, sub text,
 * content intent, Cancel action) and the API-level branch live here once;
 * callers keep their own channel id, icon, strings, and progress values in
 * the [Spec].
 */
object ProgressNotifications {
    const val PROGRESS_MAX = 100

    /** API 36 (Baklava) is the first level with `Notification.ProgressStyle`. */
    fun usesProgressStyle(sdkInt: Int = Build.VERSION.SDK_INT): Boolean = sdkInt >= Build.VERSION_CODES.BAKLAVA

    /** A notification action rendered as a framework action on API 36+ and a compat action below it. */
    data class Action(
        val iconRes: Int,
        val title: CharSequence,
        val intent: PendingIntent?,
    )

    /**
     * One ongoing progress notification to build.
     *
     * [progress] is measured on the 0..[progressMax] scale. The compat
     * branch passes that scale to `setProgress` directly; the framework
     * branch rescales onto its fixed 0..100 scale (see
     * [frameworkProgress]), so both branches render the same fraction.
     *
     * A null [progress] means indeterminate progress. Null [subText],
     * [contentIntent], and [action] leave those fields unset, so callers
     * that never set them keep their exact prior behavior. [silentOnCompat]
     * applies only to the compat branch, matching the pre-extraction Sync
     * helper whose framework branch never set it.
     */
    data class Spec(
        val channelId: String,
        val title: CharSequence,
        val text: CharSequence,
        val smallIconRes: Int,
        val progress: Int?,
        val progressMax: Int = PROGRESS_MAX,
        val subText: CharSequence? = null,
        val contentIntent: PendingIntent? = null,
        val action: Action? = null,
        val onlyAlertOnce: Boolean = false,
        val silentOnCompat: Boolean = false,
    )

    fun create(
        context: Context,
        spec: Spec,
    ): Notification =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            createFramework(context, spec)
        } else {
            createCompat(context, spec)
        }

    /**
     * The framework `ProgressStyle` progress scale is fixed at
     * 0..[PROGRESS_MAX], so a spec progress on a different
     * [Spec.progressMax] scale is rescaled onto it (ENC-1046); the
     * compat branch passes the caller's max through natively. A
     * non-positive max cannot define a scale and reads as complete
     * only when the progress reaches it, matching `setProgress`
     * clamping on the compat side; out-of-range progress clamps.
     */
    internal fun frameworkProgress(
        progress: Int,
        progressMax: Int,
    ): Int {
        if (progressMax <= 0) return if (progress >= progressMax) PROGRESS_MAX else 0
        val scaled = progress.toLong() * PROGRESS_MAX / progressMax
        return scaled.coerceIn(0L, PROGRESS_MAX.toLong()).toInt()
    }

    @RequiresApi(Build.VERSION_CODES.BAKLAVA)
    private fun createFramework(
        context: Context,
        spec: Spec,
    ): Notification {
        val style = Notification.ProgressStyle()
        if (spec.progress != null) {
            style.setProgress(frameworkProgress(spec.progress, spec.progressMax)).setStyledByProgress(true)
        } else {
            style.setProgressIndeterminate(true)
        }
        val builder =
            Notification
                .Builder(context, spec.channelId)
                .setContentTitle(spec.title)
                .setContentText(spec.text)
                .setSmallIcon(spec.smallIconRes)
                .setOngoing(true)
                .setStyle(style)
        spec.subText?.let { builder.setSubText(it) }
        spec.contentIntent?.let { builder.setContentIntent(it) }
        if (spec.onlyAlertOnce) builder.setOnlyAlertOnce(true)
        spec.action?.let { action ->
            builder.addAction(
                Notification.Action
                    .Builder(
                        Icon.createWithResource(context, action.iconRes),
                        action.title,
                        action.intent,
                    ).build(),
            )
        }
        return builder.build()
    }

    private fun createCompat(
        context: Context,
        spec: Spec,
    ): Notification {
        val builder =
            NotificationCompat
                .Builder(context, spec.channelId)
                .setContentTitle(spec.title)
                .setContentText(spec.text)
                .setSmallIcon(spec.smallIconRes)
                .setOngoing(true)
        if (spec.progress != null) {
            builder.setProgress(spec.progressMax, spec.progress, false)
        } else {
            builder.setProgress(0, 0, true)
        }
        spec.subText?.let { builder.setSubText(it) }
        spec.contentIntent?.let { builder.setContentIntent(it) }
        if (spec.onlyAlertOnce) builder.setOnlyAlertOnce(true)
        if (spec.silentOnCompat) builder.setSilent(true)
        spec.action?.let { action -> builder.addAction(action.iconRes, action.title, action.intent) }
        return builder.build()
    }
}
