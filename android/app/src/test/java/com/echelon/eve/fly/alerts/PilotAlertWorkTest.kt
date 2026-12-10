package com.echelon.eve.fly.alerts

import android.content.Context
import android.content.ContextWrapper
import androidx.work.ListenableWorker
import androidx.work.NetworkType
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import com.echelon.eve.core.model.Operation
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

class PilotAlertWorkTest {
    private val f = InboxFixture

    private class Env(
        override val prefs: PilotAlertPrefs = InMemoryPilotAlertPrefs(), var read: List<PilotInbox>? = emptyList(), var allowed: Boolean = true,
    ) : PilotAlertEnv {
        val posted = mutableListOf<InboxAlert>(); val extractors = mutableListOf<ExtractorAlert>(); var fetches = 0
        override val now = InboxFixture.now
        override suspend fun inboxes(): List<PilotInbox>? { fetches++; return read }
        override suspend fun names(inboxes: List<PilotInbox>) = InboxFixture.names
        override fun canNotify() = allowed
        override fun notify(alert: InboxAlert) { posted += alert }
        override fun notify(alert: ExtractorAlert) { extractors += alert }
    }

    private fun worker(env: PilotAlertEnv, attempt: Int = 0): PilotAlertWorker {
        val factory = object : WorkerFactory() {
            override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters): ListenableWorker = PilotAlertWorker(appContext, workerParameters, env)
        }
        return TestListenableWorkerBuilder<PilotAlertWorker>(ContextWrapper(null)).setWorkerFactory(factory).setRunAttemptCount(attempt).build()
    }

    @Test fun theWorkerLooksFirstThenTellsWhatIsNewOnce() = runBlocking {
        val env = Env(read = listOf(f.inbox(f.mail(10))))
        assertEquals(ListenableWorker.Result.success(), worker(env).doWork())
        assertTrue("the first run only looks", env.posted.isEmpty())
        env.read = listOf(f.inbox(f.mail(10), f.mail(11)))
        worker(env).doWork()
        assertEquals(listOf("mail:${f.ME}:11"), env.posted.map { it.key })
        worker(env).doWork()
        assertEquals("the next hour is silent", 1, env.posted.size)
    }

    @Test fun theWorkerDoesNothingWithEveryKindOff() = runBlocking {
        val env = Env(prefs = InMemoryPilotAlertPrefs(off = InboxAlertKind.entries.toMutableSet(), extractorOn = mutableSetOf()), read = listOf(f.inbox(f.mail(10))))
        assertEquals(ListenableWorker.Result.success(), worker(env).doWork())
        assertEquals("not even a request", 0, env.fetches); assertTrue(env.posted.isEmpty())
    }

    @Test fun withOnlyExtractorAlertsOnTheWorkerStillReads() = runBlocking {
        val prefs = InMemoryPilotAlertPrefs(off = InboxAlertKind.entries.toMutableSet())
        val stopped = AlertPlanet(40000001, "lava", null, listOf(2268L to InboxFixture.now - 3_600_000))
        val env = Env(prefs = prefs, read = listOf(PilotInbox(f.ME, "Me", planets = emptyList())))
        worker(env).doWork()
        assertEquals(1, env.fetches); assertTrue("the first run only looks", env.extractors.isEmpty())
        env.read = listOf(PilotInbox(f.ME, "Me", planets = listOf(stopped)))
        worker(env).doWork()
        assertEquals(listOf("extractor:${f.ME}:40000001:${InboxFixture.now - 3_600_000}"), env.extractors.map { it.key })
        assertTrue("no mail or calendar alert", env.posted.isEmpty())
        worker(env).doWork()
        assertEquals("the next hour is silent", 1, env.extractors.size)
    }

    @Test fun switchingMailBackOnStartsOver() = runBlocking {
        val prefs = InMemoryPilotAlertPrefs(mem = InboxMemory(mapOf(f.ME to 10L)))
        prefs.setEnabled(InboxAlertKind.Mail, false)
        prefs.setEnabled(InboxAlertKind.Mail, true)
        val env = Env(prefs = prefs, read = listOf(f.inbox(f.mail(10), f.mail(11), f.mail(12))))
        worker(env).doWork()
        assertTrue("mail that came while it was off is not a burst", env.posted.isEmpty())
        assertEquals(12L, prefs.memory().mailSeen[f.ME])
    }

    @Test fun withoutNotificationPermissionNothingCountsAsLookedAt() = runBlocking {
        val env = Env(read = listOf(f.inbox(f.mail(10))), allowed = false)
        worker(env).doWork()
        assertEquals(0, env.fetches); assertTrue(env.prefs.memory().mailSeen.isEmpty())
    }

    @Test fun aFailedReadRetriesAFewTimesThenGivesUpQuietly() = runBlocking {
        val env = Env(read = null)
        assertEquals(ListenableWorker.Result.retry(), worker(env, attempt = 0).doWork())
        assertEquals(ListenableWorker.Result.success(), worker(env, attempt = PilotAlertWorker.MAX_RETRIES).doWork())
        assertTrue(env.posted.isEmpty())
    }

    @Test fun theJobIsHourlyUniqueAndNeedsANetwork() {
        val r = PilotAlertScheduler.request()
        assertEquals(TimeUnit.HOURS.toMillis(1), r.workSpec.intervalDuration)
        assertEquals(NetworkType.CONNECTED, r.workSpec.constraints.requiredNetworkType)
        assertEquals("pilot-alerts", PilotAlertScheduler.UNIQUE_NAME)
    }

    @Test fun anOperationIsReadOnlyWhenAllowed() {
        val value = buildJsonObject { put("mails", JsonPrimitive(0)) }
        assertEquals(value, Operation(permission = true, value = value).readable())
        assertNull(Operation(permission = false, value = value).readable())
        assertNull(Operation(value = JsonPrimitive(1)).readable())
        assertNull((null as Operation?).readable())
    }
}
