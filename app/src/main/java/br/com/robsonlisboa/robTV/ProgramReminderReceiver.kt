package br.com.robsonlisboa.robTV

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat

class ProgramReminderReceiver : BroadcastReceiver() {
    companion object {
        const val EXTRA_CHANNEL = "extra_channel"
        const val EXTRA_PROGRAM = "extra_program"
        const val EXTRA_START = "extra_start"
        private const val CHANNEL_ID = "rosa_tv_program_reminders"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val channelName = intent.getStringExtra(EXTRA_CHANNEL).orEmpty()
        val programName = intent.getStringExtra(EXTRA_PROGRAM).orEmpty()
        val startTime = intent.getLongExtra(EXTRA_START, 0L)
        if (programName.isBlank()) return

        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Lembretes de programação",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply { description = "Avisos de programas marcados no guia da ROSA TV." }
            )
        }

        val openApp = PendingIntent.getActivity(
            context,
            (channelName + "|" + startTime).hashCode(),
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_rosa_tv)
            .setContentTitle("Vai começar: $programName")
            .setContentText(if (channelName.isBlank()) "Seu programa começa em 5 minutos." else "$channelName • começa em 5 minutos")
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        try {
            NotificationManagerCompat.from(context)
                .notify((channelName + "|" + startTime).hashCode(), notification)
        } catch (_: SecurityException) {
            // A permissão de notificações pode ter sido revogada depois do agendamento.
        }
    }
}
