package io.writeopia.core.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.writeopia.core.presentations.api.WebPresentation

/**
 * The notification of a presentation job followed by [PresentationJobWorker]: one per job, which
 * tells the stage while it runs and is replaced by the result. Only the worker writes it.
 */
internal class PresentationJobNotifications(private val context: Context) {

    fun working(jobId: String, stage: String) {
        notify(
            jobId,
            builder()
                .setContentTitle(context.getString(R.string.presentation_job_title))
                .setContentText(stage)
                .setProgress(0, 0, true)
                .setContentIntent(openAppIntent())
        )
    }

    fun done(jobId: String, presentation: WebPresentation) {
        notify(
            jobId,
            builder()
                .setContentTitle(context.getString(R.string.presentation_job_done))
                .setContentText(presentation.title.ifBlank { context.getString(R.string.presentation_job_done_text) })
                .setContentIntent(openUrlIntent(jobId, presentation.url) ?: openAppIntent())
                .setAutoCancel(true)
        )
    }

    fun failed(jobId: String, reason: String?) {
        notify(
            jobId,
            builder()
                .setContentTitle(context.getString(R.string.presentation_job_failed))
                .apply { reason?.takeIf { it.isNotBlank() }?.let { setContentText(it) } }
                .setStyle(NotificationCompat.BigTextStyle())
                .setContentIntent(openAppIntent())
                .setAutoCancel(true)
        )
    }

    fun cancel(jobId: String) {
        NotificationManagerCompat.from(context).cancel(notificationId(jobId))
    }

    private fun builder() =
        NotificationCompat.Builder(context, AiTaskNotifier.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_ai)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)

    private fun notify(jobId: String, builder: NotificationCompat.Builder) {
        if (!canNotify()) return
        createChannel()
        NotificationManagerCompat.from(context).notify(notificationId(jobId), builder.build())
    }

    private fun openAppIntent(): PendingIntent? {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK)
            ?: return null
        return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun openUrlIntent(jobId: String, url: String): PendingIntent? {
        if (url.isBlank()) return null
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return PendingIntent.getActivity(
            context,
            notificationId(jobId),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }

    private fun canNotify(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    /** The AI tasks channel, made here too: the worker may run in a process no screen opened. */
    private fun createChannel() {
        val channel = NotificationChannel(
            AiTaskNotifier.CHANNEL_ID,
            context.getString(R.string.ai_tasks_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply { description = context.getString(R.string.ai_tasks_channel_description) }
        NotificationManagerCompat.from(context).createNotificationChannel(channel)
    }

    /** Apart from the ids [AiTaskNotifier] hands out (1, 2, 3…), and stable for a job. */
    private fun notificationId(jobId: String): Int = FIRST_ID + (jobId.hashCode() and 0x00FF_FFFF)

    private companion object {
        const val FIRST_ID = 0x0100_0000
    }
}
