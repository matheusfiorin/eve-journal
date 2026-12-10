package com.echelon.eve.fly.alerts

import android.Manifest
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.echelon.eve.EchelonApp
import com.echelon.eve.core.api.ApiError
import com.echelon.eve.core.esi.eveNames
import com.echelon.eve.core.model.Operation
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.fly.calendar.parseCalendar
import com.echelon.eve.fly.mail.parseMailBox
import kotlinx.serialization.json.JsonObject
import java.util.concurrent.TimeUnit

// Local pilot alerts: an hourly WorkManager job reads GET /api/session with each pilot's own session on this phone and
// tells what is new in their EVE mail and which calendar events start within a day (the rules are in InboxAlerts.kt).
// The Worker reads both with the pilot's other extras, so hourly is as fresh as it gets; the job needs a network and runs whether or not the app is open. It reads
// only the sessions this phone holds, so a pilot's alerts never show on the wingmate's phone.

/** Where the switches and the memory live. */
interface PilotAlertPrefs {
    fun enabled(kind: InboxAlertKind): Boolean
    /** Switching a kind on starts it over: the next run takes the inbox as it is, so old mail is not told. */
    fun setEnabled(kind: InboxAlertKind, on: Boolean)
    fun memory(): InboxMemory
    fun setMemory(memory: InboxMemory)
}

fun PilotAlertPrefs.enabledKinds() = InboxAlertKind.entries.filter { enabled(it) }.toSet()

/** SharedPreferences "pilot_alerts": every kind on by default; the newest mail looked at, per pilot; the events told. */
class SharedPilotAlertPrefs(private val sp: SharedPreferences) : PilotAlertPrefs {
    constructor(context: Context) : this(context.applicationContext.getSharedPreferences("pilot_alerts", Context.MODE_PRIVATE))
    override fun enabled(kind: InboxAlertKind) = sp.getBoolean("on:${kind.id}", true)
    override fun setEnabled(kind: InboxAlertKind, on: Boolean) {
        val e = sp.edit().putBoolean("on:${kind.id}", on)
        if (on && kind == InboxAlertKind.Mail) e.remove(MAIL_SEEN)
        e.apply()
    }
    override fun memory() = InboxMemory(
        mailSeen = sp.getStringSet(MAIL_SEEN, emptySet()).orEmpty().mapNotNull { entry ->
            val (pilot, mail) = entry.split('=').takeIf { it.size == 2 } ?: return@mapNotNull null
            (pilot.toLongOrNull() ?: return@mapNotNull null) to (mail.toLongOrNull() ?: return@mapNotNull null)
        }.toMap(),
        told = sp.getStringSet(TOLD, emptySet()).orEmpty().toSet(),
    )
    override fun setMemory(memory: InboxMemory) {
        sp.edit().putStringSet(MAIL_SEEN, memory.mailSeen.map { (p, m) -> "$p=$m" }.toSet()).putStringSet(TOLD, memory.told).apply()
    }

    private companion object { const val MAIL_SEEN = "mail-seen"; const val TOLD = "told" }
}

/** Switches and memory in memory: previews, screenshots and tests. */
class InMemoryPilotAlertPrefs(private val off: MutableSet<InboxAlertKind> = mutableSetOf(), private var mem: InboxMemory = InboxMemory()) : PilotAlertPrefs {
    override fun enabled(kind: InboxAlertKind) = kind !in off
    override fun setEnabled(kind: InboxAlertKind, on: Boolean) {
        if (on) { off -= kind; if (kind == InboxAlertKind.Mail) mem = mem.copy(mailSeen = emptyMap()) } else off += kind
    }
    override fun memory() = mem
    override fun setMemory(memory: InboxMemory) { mem = memory }
}

/** What one run reads or posts; the real one talks to the app, a test supplies its own. */
interface PilotAlertEnv {
    val prefs: PilotAlertPrefs
    val now: Long
    /** The private data of each pilot signed in on this phone, read with that pilot's session; null when none could be read. */
    suspend fun inboxes(): List<PilotInbox>?
    suspend fun names(inboxes: List<PilotInbox>): InboxNames
    /** False when notifications are not allowed: nothing is told, and nothing counts as looked at. */
    fun canNotify(): Boolean
    fun notify(alert: InboxAlert)
}

class PilotAlertWorker(context: Context, params: WorkerParameters, private val env: PilotAlertEnv) : CoroutineWorker(context, params) {
    /** What WorkManager's default factory calls: the real environment. */
    constructor(context: Context, params: WorkerParameters) : this(context, params, AppPilotAlertEnv((context.applicationContext as EchelonApp).container))

    override suspend fun doWork(): Result {
        val enabled = env.prefs.enabledKinds()
        if (enabled.isEmpty()) return Result.success()
        if (!env.canNotify()) return Result.success()
        val inboxes = env.inboxes() ?: return if (runAttemptCount < MAX_RETRIES) Result.retry() else Result.success()
        val run = evaluateInboxAlerts(inboxes, enabled, env.prefs.memory(), env.now, env.names(inboxes))
        run.alerts.forEach { env.notify(it) }
        env.prefs.setMemory(run.memory)
        return Result.success()
    }

    companion object { const val MAX_RETRIES = 3 }
}

object PilotAlertScheduler {
    const val UNIQUE_NAME = "pilot-alerts"

    /** Hourly, only with a network. */
    fun request(): PeriodicWorkRequest = PeriodicWorkRequest.Builder(PilotAlertWorker::class.java, 1, TimeUnit.HOURS)
        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        .addTag(UNIQUE_NAME)
        .build()

    /** Unique work: calling it again (every app start) keeps the schedule it already has. */
    fun schedule(context: Context) {
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(UNIQUE_NAME, ExistingPeriodicWorkPolicy.KEEP, request())
    }
}

/** An operation's value when the pilot allowed it and it was read, else null. */
internal fun Operation?.readable(): JsonObject? = this?.takeIf { it.permission != false }?.value as? JsonObject

/** The app's side of a run: the sessions on this phone, ESI names and the notifications. */
class AppPilotAlertEnv(private val c: com.echelon.eve.AppContainer) : PilotAlertEnv {
    private val context = c.app
    override val prefs: PilotAlertPrefs = SharedPilotAlertPrefs(context)
    override val now: Long get() = System.currentTimeMillis()

    override suspend fun inboxes(): List<PilotInbox>? {
        runCatching { c.sessions.load() } // the job may start the process: read the sealed sessions first
        val signedIn = Pilot.entries.mapNotNull { p -> c.sessions.token(p.id)?.let { p to it } }
        if (signedIn.isEmpty()) return emptyList() // nobody signed in here: nothing to watch, nothing to retry
        val got = mutableListOf<PilotInbox>()
        var failed = false
        for ((pilot, token) in signedIn) {
            try {
                val record = c.api.session(token)
                if (record.characterId != pilot.id) continue // never tell one pilot's mail or events as another's
                got += PilotInbox(pilot.id, pilot.displayName,
                    mail = record.op("mail").readable()?.let(::parseMailBox),
                    calendar = record.op("calendar").readable()?.let(::parseCalendar))
            } catch (e: ApiError) { if (e !is ApiError.Expired) failed = true }
        }
        return if (got.isEmpty() && failed) null else got
    }

    override suspend fun names(inboxes: List<PilotInbox>): InboxNames {
        val ids = inboxes.flatMap { i -> i.mail?.mails.orEmpty().filter { !it.read }.mapNotNull { it.from } }.filter { it > 0 }.distinct()
        if (ids.isNotEmpty()) runCatching { c.eveNames.resolve(ids) }
        return InboxNames { c.eveNames.name(it) }
    }

    override fun canNotify() = android.os.Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    override fun notify(alert: InboxAlert) = PilotAlerts.show(context, alert.kind.channel, alert.title, alert.body, alert.key, alert.route, alert.lines)
}
