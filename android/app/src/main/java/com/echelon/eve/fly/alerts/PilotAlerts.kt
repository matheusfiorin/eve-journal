package com.echelon.eve.fly.alerts

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.echelon.eve.MainActivity
import com.echelon.eve.R

object PilotAlerts {
    const val CHANNEL_SKILLS = "pilot_skills"
    const val CHANNEL_MARKET = "pilot_market"
    const val CHANNEL_CONTRACTS = "pilot_contracts"
    const val CHANNEL_LOSSES = "pilot_losses"
    const val CHANNEL_INDUSTRY = "pilot_industry"
    const val CHANNEL_PI = "pilot_pi"
    const val CHANNEL_MAIL = "pilot_mail"
    const val CHANNEL_CALENDAR = "pilot_calendar"

    fun ensureChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        fun make(id: String, name: String, importance: Int, description: String) {
            if (nm.getNotificationChannel(id) != null) return
            nm.createNotificationChannel(NotificationChannel(id, name, importance).apply {
                this.description = description
                setShowBadge(true)
            })
        }
        make(CHANNEL_SKILLS, "Skill queue", NotificationManager.IMPORTANCE_DEFAULT, "Skill queue empty or ending soon")
        make(CHANNEL_MARKET, "Market orders", NotificationManager.IMPORTANCE_DEFAULT, "Order filled, expired, or outbid")
        make(CHANNEL_CONTRACTS, "Contracts", NotificationManager.IMPORTANCE_DEFAULT, "Contract accepted, completed, or expiring")
        make(CHANNEL_LOSSES, "Ship losses", NotificationManager.IMPORTANCE_HIGH, "You lost a ship")
        make(CHANNEL_INDUSTRY, "Industry jobs", NotificationManager.IMPORTANCE_DEFAULT, "Industry job ready for delivery")
        make(CHANNEL_PI, "Planetary industry", NotificationManager.IMPORTANCE_LOW, "Extractor expired")
        make(CHANNEL_MAIL, "EVE mail", NotificationManager.IMPORTANCE_DEFAULT, "A new mail in your EVE inbox")
        make(CHANNEL_CALENDAR, "Calendar events", NotificationManager.IMPORTANCE_DEFAULT, "An EVE calendar event starts within 24 hours")
    }

    /** [lines], when given, are what the notification shows expanded (one per mail, say) instead of [body]. */
    fun show(context: Context, channel: String, title: String, body: String, tag: String, openScreen: String? = null, lines: List<String> = emptyList()) {
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return

        ensureChannels(context)
        val intent = openScreen?.let { MainActivity.open(context, it) }
            ?: Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val open = PendingIntent.getActivity(
            context, tag.hashCode(), intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val style = if (lines.isEmpty()) NotificationCompat.BigTextStyle().bigText(body)
            else NotificationCompat.InboxStyle().also { s -> lines.forEach { s.addLine(it) } }.setSummaryText(body)
        val n = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat_echelon)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(style)
            .setAutoCancel(true)
            .setContentIntent(open)
            .setColor(0xFFA58CFF.toInt())
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(tag, 0, n) }
    }

    fun channelForKind(kind: String): String = when {
        kind.startsWith("queue") -> CHANNEL_SKILLS
        kind.startsWith("order") || kind == "outbid" -> CHANNEL_MARKET
        kind.startsWith("contract") -> CHANNEL_CONTRACTS
        kind == "loss" -> CHANNEL_LOSSES
        kind.startsWith("job") -> CHANNEL_INDUSTRY
        kind.startsWith("extractor") -> CHANNEL_PI
        else -> CHANNEL_MARKET
    }

}
