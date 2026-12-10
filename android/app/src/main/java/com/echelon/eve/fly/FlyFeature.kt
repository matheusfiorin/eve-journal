package com.echelon.eve.fly

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import android.content.ClipData
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.echelon.eve.core.model.Pilot
import com.echelon.eve.fly.cockpit.cockpitRow
import com.echelon.eve.fly.cockpit.CockpitRoute
import com.echelon.eve.fly.cockpit.PollLive
import com.echelon.eve.fly.fit.FitScreen
import com.echelon.eve.fly.fit.FitUi
import com.echelon.eve.fly.jobs.JobsScreen
import com.echelon.eve.fly.jobs.JobsUi
import com.echelon.eve.fly.live.LiveScreen
import com.echelon.eve.fly.live.LiveUi
import com.echelon.eve.fly.clones.ClonesLoader
import com.echelon.eve.fly.clones.ClonesScreen
import com.echelon.eve.fly.clones.ClonesUi
import com.echelon.eve.fly.skillbrowser.SkillBrowserLoader
import com.echelon.eve.fly.skillbrowser.SkillBrowserScreen
import com.echelon.eve.fly.skillbrowser.SkillBrowserUi
import com.echelon.eve.fly.contracts.ContractsLoader
import com.echelon.eve.fly.contracts.ContractsScreen
import com.echelon.eve.fly.contracts.ContractsUi
import com.echelon.eve.fly.status.ServerStatusLoader
import com.echelon.eve.fly.status.ServerStatusScreen
import com.echelon.eve.fly.status.ServerStatusUi
import com.echelon.eve.fly.orders.OrdersLoader
import com.echelon.eve.fly.orders.OrdersScreen
import com.echelon.eve.fly.orders.OrdersUi
import com.echelon.eve.fly.wallet.WalletLoader
import com.echelon.eve.fly.wallet.WalletScreen
import com.echelon.eve.fly.wallet.WalletUi
import com.echelon.eve.fly.profile.ProfileLoader
import com.echelon.eve.fly.profile.ProfileScreen
import com.echelon.eve.fly.profile.ProfileUi
import com.echelon.eve.fly.skills.SkillQueueScreen
import com.echelon.eve.fly.skills.SkillsUi
import com.echelon.eve.fly.timers.TimerActions
import com.echelon.eve.fly.timers.TimerBoard
import com.echelon.eve.fly.timers.TimersScreen
import com.echelon.eve.nav.Destination
import com.echelon.eve.nav.Feature
import com.echelon.eve.nav.FeatureRegistry
import com.echelon.eve.nav.LocalAppContainer
import com.echelon.eve.nav.RowLive
import com.echelon.eve.nav.ScreenContext
import com.echelon.eve.nav.SubScreen
import com.echelon.eve.core.esi.eveNames
import com.echelon.eve.ui.EchelonIcons
import com.echelon.eve.ui.components.Countdown
import com.echelon.eve.ui.components.EchelonCard
import com.echelon.eve.ui.components.rememberNow
import com.echelon.eve.ui.theme.Echelon
import com.echelon.eve.ui.theme.Spacing

/**
 * FLY: help during play (the Cockpit, timers shared with the wingmate, the wing, where you are, your fit), and the
 * Pilot tab's screens (profile, skills, wallet, mail, killmails …), which this feature registers in Destination.Pilot.
 */
object FlyFeature : Feature {
    override val destination = Destination.Fly
    /** Timers outlive the process: the store reads them back and restarts the service while one still counts down. */
    override fun start(container: com.echelon.eve.AppContainer) {
        container.fly.timers
        // The home-screen widget follows the timers and the last place for the life of the process.
        com.echelon.eve.fly.cockpit.CockpitWidget.watch(container.app, container.scope)
        // The pilot widgets (skill training, ISK, summary) follow the flying pilot's snapshot (fly/widgets/PilotWidgets.kt).
        com.echelon.eve.fly.widgets.PilotWidgets.watch(container.app, container.scope)
        // New EVE mail and events within a day, from each signed-in pilot's own snapshot, every hour (fly/alerts/PilotAlertWork.kt).
        runCatching { com.echelon.eve.fly.alerts.PilotAlertScheduler.schedule(container.app) }
    }
    override fun install(registry: FeatureRegistry) {
        // In flight: the Cockpit first, fed live (where you are, the next timer), then the tools you keep open while you play.
        registry.register(destination, SubScreen("cockpit", "Cockpit", "Where you are, the next timer and one-tap calls", EchelonIcons.Gauge, 1, section = IN_FLIGHT, live = { cockpitLive(it) }) { CockpitRoute(it) })
        registry.register(destination, SubScreen("timers", "Timers", "Gas sites, mining cycles, despawn and cyno", EchelonIcons.Timer, 5, section = IN_FLIGHT, live = { com.echelon.eve.fly.timers.timersLive() }) { com.echelon.eve.fly.timers.TimersRoute(it) })
        registry.register(destination, SubScreen("wing", "Wing", "Calls, shared plans and who is online", EchelonIcons.Wing, 10, section = IN_FLIGHT, live = { com.echelon.eve.fly.wing.wingLive(it) }) { com.echelon.eve.fly.wing.WingRoute(it) })
        registry.register(destination, SubScreen("live", "Where I am", "Live location and ship from EVE", EchelonIcons.Route, 20, section = IN_FLIGHT) { LiveRoute(it) })
        registry.register(destination, SubScreen("fit", "Current fit", "Copy as EFT", EchelonIcons.Fly, 30, section = IN_FLIGHT) { FitRoute(it) })

        // The Pilot tab: the pilot's own reference, looked up rather than used while playing. The screens stay in this
        // package; each keeps its old "Fly/<key>" route as an alias, so posted notifications, widgets and links still open it.
        val pilot = Destination.Pilot
        // Who they are and what they train.
        registry.register(pilot, SubScreen("profile", "Pilot profile", "Race, attributes, corp history", EchelonIcons.Pilot, 10, section = CHARACTER, aliases = fromFly("profile")) { ProfileRoute(it) })
        registry.register(pilot, SubScreen("clones", "Clones", "Jump clones, implants, cooldown timer", EchelonIcons.Pilot, 12, section = CHARACTER, aliases = fromFly("clones")) { ClonesRoute(it) })
        registry.register(pilot, SubScreen("skills", "Skill queue", "What is training and when it ends", EchelonIcons.Pilot, 14, section = CHARACTER, aliases = fromFly("skills")) { SkillsRoute(it) })
        registry.register(pilot, SubScreen("skillbrowser", "All skills", "Browse every skill by group", EchelonIcons.Sparkle, 16, section = CHARACTER, aliases = fromFly("skillbrowser")) { SkillBrowserRoute(it) })
        // Their ISK and what earns it.
        registry.register(pilot, SubScreen("wallet", "Wallet", "ISK balance, journal, transactions", EchelonIcons.Logbook, 20, section = MONEY, aliases = fromFly("wallet")) { WalletRoute(it) })
        registry.register(pilot, SubScreen("orders", "Market Orders", "Open orders and history", EchelonIcons.Logbook, 22, section = MONEY, aliases = fromFly("orders")) { OrdersRoute(it) })
        registry.register(pilot, SubScreen("contracts", "Contracts", "Item exchange, courier, auction", EchelonIcons.Logbook, 24, section = MONEY, aliases = fromFly("contracts")) { ContractsRoute(it) })
        registry.register(pilot, SubScreen("jobs", "Industry jobs", "Ready to deliver and in progress", EchelonIcons.Check, 26, section = MONEY, aliases = fromFly("jobs")) { JobsRoute(it) })
        // Mail, events and people.
        registry.register(pilot, SubScreen("mail", "EVE Mail", "Inbox by label, read mails", EchelonIcons.Logbook, 30, section = COMMUNICATION, aliases = fromFly("mail")) { com.echelon.eve.fly.mail.MailRoute(it) })
        registry.register(pilot, SubScreen("calendar", "Calendar", "Upcoming events and their details", EchelonIcons.Calendar, 32, section = COMMUNICATION, aliases = fromFly("calendar")) { com.echelon.eve.fly.calendar.CalendarRoute(it) })
        registry.register(pilot, SubScreen("contacts", "Contacts", "Standings by label, with search", EchelonIcons.Wing, 34, section = COMMUNICATION, aliases = fromFly("contacts")) { com.echelon.eve.fly.contacts.ContactsRoute(it) })
        // Looking things up. Server status stays the last row here until the sync sheet carries it.
        registry.register(pilot, SubScreen("killmails", "Killmails", "Kills and losses: attackers, final blow, items", EchelonIcons.Fly, 40, section = REFERENCE, aliases = fromFly("killmails")) { com.echelon.eve.fly.killmails.KillmailsRoute(it) })
        registry.register(pilot, SubScreen("items", "Item database", "Every item by category and group, with attributes", EchelonIcons.Search, 42, section = REFERENCE, aliases = fromFly("items")) { com.echelon.eve.fly.itembrowser.ItemBrowserRoute(it) })
        registry.register(pilot, SubScreen("server", "Server Status", "Tranquility online status", EchelonIcons.Route, 49, section = REFERENCE, aliases = fromFly("server")) { ServerStatusRoute(it) })
    }
}

/** The route a screen had before it moved from Fly to the Pilot tab: kept as its alias (nav/Routes.kt). */
private fun fromFly(key: String) = listOf("Fly/$key")

// The hubs' sections (nav.SubScreen.section), in the order of their first rows: Fly's one, then the Pilot tab's.
private const val IN_FLIGHT = "In flight"
private const val CHARACTER = "Character"
private const val MONEY = "Money and industry"
private const val COMMUNICATION = "Communication"
private const val REFERENCE = "Combat and reference"

/** The Cockpit row's live line: where the flying pilot was last read and the next timer counting down. */
@Composable
private fun cockpitLive(ctx: ScreenContext): RowLive {
    val container = LocalAppContainer.current
    val now = rememberNow()
    val timers = container?.fly?.timers?.timers?.collectAsStateWithLifecycle()?.value?.values.orEmpty()
    val live = container?.fly?.cockpit?.state?.collectAsStateWithLifecycle()?.value
    val me = live?.ui?.me?.takeIf { live.pilot == ctx.pilot }
    return cockpitRow(me, TimerBoard.of(timers, now).next, now)
}


@Composable
private fun LiveRoute(ctx: ScreenContext) {
    val container = LocalAppContainer.current
    val now = rememberNow(periodMillis = 1_000)
    if (container == null) { LiveScreen(ctx.pilot, LiveUi(), now, onRefresh = {}); return }
    // The cockpit's schedule: one read a minute or so while this is open, shared with the cockpit (no double reads).
    val live = container.fly.cockpit
    PollLive(live, ctx.pilot)
    val state by live.state.collectAsStateWithLifecycle()
    val ui = if (state.pilot == ctx.pilot) state.ui.copy(loading = state.reading && state.ui.me == null) else LiveUi(loading = true)
    LiveScreen(ctx.pilot, ui, now, onRefresh = live::refresh, nextAt = state.nextAt.takeIf { state.pilot == ctx.pilot && !state.reading })
}

@Composable
private fun FitRoute(ctx: ScreenContext) {
    val container = LocalAppContainer.current
    var picked by rememberSaveable(ctx.pilot) { mutableStateOf(ctx.pilot?.name) }
    val pilot = picked?.let { runCatching { Pilot.valueOf(it) }.getOrNull() }
    val pilots = container?.pilots?.pilots?.collectAsStateWithLifecycle()?.value
    val wing = container?.wing?.wing?.collectAsStateWithLifecycle()?.value
    var ui by remember(pilot) { mutableStateOf(pilot?.let { FitUi(it, loading = true) }) }
    LaunchedEffect(pilot, pilots, wing) {
        if (pilot == null || container == null) return@LaunchedEffect
        ui = runCatching { FlyLoader(container).fit(pilot) }.getOrElse { FitUi(pilot, note = "The fit could not be read: ${it.message}") }
    }
    val clipboard = LocalClipboard.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    FitScreen(ui, ctx.pilot, onPick = { picked = it.name }, onCopy = { text ->
        scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("EFT fit", text))) }
        Toast.makeText(context, "Fit copied. Paste it into EVE’s fitting window (Import from clipboard).", Toast.LENGTH_SHORT).show()
    })
}

@Composable
private fun SkillsRoute(ctx: ScreenContext) {
    val container = LocalAppContainer.current
    val now = rememberNow()
    var picked by rememberSaveable(ctx.pilot) { mutableStateOf(ctx.pilot?.name) }
    val pilot = picked?.let { runCatching { Pilot.valueOf(it) }.getOrNull() }
    val pilots = container?.pilots?.pilots?.collectAsStateWithLifecycle()?.value
    var ui by remember(pilot) { mutableStateOf<SkillsUi?>(pilot?.let { SkillsUi(it) }) }
    // The queue is re-read when the pilots refresh, and every minute so a finished skill moves off the top.
    val minute = now / 60_000
    LaunchedEffect(pilot, pilots, minute) {
        if (pilot == null || container == null) return@LaunchedEffect
        ui = FlyLoader(container).skills(pilot, System.currentTimeMillis())
    }
    SkillQueueScreen(ui, now, onPick = { picked = it.name })
}

@Composable
private fun JobsRoute(ctx: ScreenContext) {
    val container = LocalAppContainer.current
    val now = rememberNow()
    val pilots = container?.pilots?.pilots?.collectAsStateWithLifecycle()?.value
    val wing = container?.wing?.wing?.collectAsStateWithLifecycle()?.value
    var ui by remember { mutableStateOf(JobsUi(loading = container != null)) }
    LaunchedEffect(pilots, wing) {
        container ?: return@LaunchedEffect
        ui = runCatching { FlyLoader(container).jobs(System.currentTimeMillis()) }.getOrElse { JobsUi(notes = listOf("Jobs could not be read: ${it.message}")) }
    }
    JobsScreen(ui, now)
}

@Composable
private fun ProfileRoute(ctx: ScreenContext) {
    val container = LocalAppContainer.current
    var picked by rememberSaveable(ctx.pilot) { mutableStateOf(ctx.pilot?.name) }
    val pilot = picked?.let { runCatching { Pilot.valueOf(it) }.getOrNull() }
    val pilots = container?.pilots?.pilots?.collectAsStateWithLifecycle()?.value
    var ui by remember(pilot) { mutableStateOf(ProfileUi(pilot = pilot, loading = container != null)) }
    val names = container?.eveNames?.names?.collectAsStateWithLifecycle()?.value ?: emptyMap()
    LaunchedEffect(pilot, pilots) {
        if (pilot == null || container == null) return@LaunchedEffect
        ui = runCatching { ProfileLoader(container).load(pilot) }.getOrElse {
            ProfileUi(pilot = pilot, note = "The profile could not be read: ${it.message}")
        }
    }
    ProfileScreen(pilot, ui, names)
}

@Composable
private fun ClonesRoute(ctx: ScreenContext) {
    val container = LocalAppContainer.current
    val now = rememberNow(periodMillis = 60_000)
    var picked by rememberSaveable(ctx.pilot) { mutableStateOf(ctx.pilot?.name) }
    val pilot = picked?.let { runCatching { Pilot.valueOf(it) }.getOrNull() }
    val pilots = container?.pilots?.pilots?.collectAsStateWithLifecycle()?.value
    var ui by remember(pilot) { mutableStateOf(ClonesUi(pilot = pilot, loading = container != null)) }
    val names = container?.eveNames?.names?.collectAsStateWithLifecycle()?.value ?: emptyMap()
    LaunchedEffect(pilot, pilots) {
        if (pilot == null || container == null) return@LaunchedEffect
        ui = runCatching { ClonesLoader(container).load(pilot) }.getOrElse {
            ClonesUi(pilot = pilot, note = "Clones could not be read: ${it.message}")
        }
    }
    ClonesScreen(pilot, ui, now, names)
}

@Composable
private fun SkillBrowserRoute(ctx: ScreenContext) {
    val container = LocalAppContainer.current
    var picked by rememberSaveable(ctx.pilot) { mutableStateOf(ctx.pilot?.name) }
    val pilot = picked?.let { runCatching { Pilot.valueOf(it) }.getOrNull() }
    val pilots = container?.pilots?.pilots?.collectAsStateWithLifecycle()?.value
    var ui by remember(pilot) { mutableStateOf(SkillBrowserUi(pilot = pilot, loading = container != null)) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(pilot, pilots) {
        if (pilot == null || container == null) return@LaunchedEffect
        ui = runCatching { SkillBrowserLoader(container).loadGroups(pilot) }.getOrElse {
            SkillBrowserUi(pilot = pilot, note = "Skills could not be loaded: ${it.message}")
        }
    }

    SkillBrowserScreen(pilot, ui, onExpandGroup = { group ->
        if (pilot == null || container == null) return@SkillBrowserScreen
        ui = ui.copy(loadingGroup = group.groupId)
        scope.launch {
            val skills = runCatching { SkillBrowserLoader(container).loadGroupSkills(group.groupId, group.typeIds, pilot) }.getOrDefault(emptyList())
            ui = ui.copy(
                expandedSkills = ui.expandedSkills + (group.groupId to skills),
                loadingGroup = if (ui.loadingGroup == group.groupId) null else ui.loadingGroup,
            )
        }
    })
}

@Composable
private fun WalletRoute(ctx: ScreenContext) {
    val container = LocalAppContainer.current
    var picked by rememberSaveable(ctx.pilot) { mutableStateOf(ctx.pilot?.name) }
    val pilot = picked?.let { runCatching { Pilot.valueOf(it) }.getOrNull() }
    val pilots = container?.pilots?.pilots?.collectAsStateWithLifecycle()?.value
    var ui by remember(pilot) { mutableStateOf(WalletUi(pilot = pilot, loading = container != null)) }
    LaunchedEffect(pilot, pilots) {
        if (pilot == null || container == null) return@LaunchedEffect
        ui = runCatching { WalletLoader(container).load(pilot) }.getOrElse {
            WalletUi(pilot = pilot, note = "Wallet could not be read: ${it.message}")
        }
    }
    WalletScreen(pilot, ui)
}

@Composable
private fun OrdersRoute(ctx: ScreenContext) {
    val container = LocalAppContainer.current
    val now = rememberNow(periodMillis = 60_000)
    var picked by rememberSaveable(ctx.pilot) { mutableStateOf(ctx.pilot?.name) }
    val pilot = picked?.let { runCatching { Pilot.valueOf(it) }.getOrNull() }
    val pilots = container?.pilots?.pilots?.collectAsStateWithLifecycle()?.value
    var ui by remember(pilot) { mutableStateOf(OrdersUi(pilot = pilot, loading = container != null)) }
    LaunchedEffect(pilot, pilots) {
        if (pilot == null || container == null) return@LaunchedEffect
        ui = runCatching { OrdersLoader(container).load(pilot) }.getOrElse {
            OrdersUi(pilot = pilot, note = "Orders could not be read: ${it.message}")
        }
    }
    OrdersScreen(pilot, ui, now)
}

@Composable
private fun ContractsRoute(ctx: ScreenContext) {
    val container = LocalAppContainer.current
    var picked by rememberSaveable(ctx.pilot) { mutableStateOf(ctx.pilot?.name) }
    val pilot = picked?.let { runCatching { Pilot.valueOf(it) }.getOrNull() }
    val pilots = container?.pilots?.pilots?.collectAsStateWithLifecycle()?.value
    var ui by remember(pilot) { mutableStateOf(ContractsUi(pilot = pilot, loading = container != null)) }
    LaunchedEffect(pilot, pilots) {
        if (pilot == null || container == null) return@LaunchedEffect
        ui = runCatching { ContractsLoader(container).load(pilot) }.getOrElse {
            ContractsUi(pilot = pilot, note = "Contracts could not be read: ${it.message}")
        }
    }
    ContractsScreen(pilot, ui)
}

@Composable
private fun ServerStatusRoute(@Suppress("UNUSED_PARAMETER") ctx: ScreenContext) {
    val container = LocalAppContainer.current
    var ui by remember { mutableStateOf(ServerStatusUi(loading = container != null)) }
    LaunchedEffect(Unit) {
        if (container == null) return@LaunchedEffect
        ui = runCatching { ServerStatusLoader(container).load() }.getOrElse {
            ServerStatusUi(note = "Server status could not be read: ${it.message}")
        }
    }
    ServerStatusScreen(ui)
}
