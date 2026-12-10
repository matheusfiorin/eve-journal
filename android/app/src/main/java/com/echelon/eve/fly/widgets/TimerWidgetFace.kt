package com.echelon.eve.fly.widgets

import com.echelon.eve.core.model.Pilot
import com.echelon.eve.core.wing.WingTimer
import com.echelon.eve.fly.cockpit.QuickTimer
import com.echelon.eve.fly.cockpit.pipTarget
import com.echelon.eve.fly.timers.TimerBoard
import com.echelon.eve.fly.timers.TimerKind
import com.echelon.eve.fly.timers.ownedBy
import com.echelon.eve.ui.format.clock

// What the 2×2 timer widget shows (TimerWidget draws it), worked out from plain data so TimerWidgetFaceTest pins it.

/** The widget's one button: pause or resume the flying pilot's own timer, else start the next mining cycle. */
enum class TimerWidgetAction { None, Pause, Resume, StartCycle }

/**
 * The 2×2 timer widget's face: one timer, big. [title] is the timer's name; [state] says whose it is and whether it runs;
 * [endsAt] is set while it runs (a ticking chronometer), else [time] is held still (paused: what is left; idle: the
 * mining cycle's length). [progress] (0..1) draws the thin line under a running timer; [more] counts the other timers
 * on the board, running or paused ("+2"); [timerId] is the shown timer's, for [action].
 */
data class TimerWidgetFace(
    val title: String,
    val state: String,
    val endsAt: Long?,
    val time: String,
    val paused: Boolean,
    val progress: Float?,
    val more: String,
    val action: TimerWidgetAction,
    val timerId: String?,
)

/**
 * The timer the widget shows and how, as the picture-in-picture window picks it ([pipTarget]): the flying pilot's own
 * soonest-ending running timer, else their own paused one (so Resume stays in reach), else the board's next (the
 * wingmate's). Pause and Resume are for the pilot's own timer only (the room lets only the owner change one); when the
 * shown timer is the wingmate's, or nothing is going, the button starts the pilot's next mining cycle at the length
 * they last used, as the Cockpit widget always offers it.
 */
fun timerWidgetFace(timers: Collection<WingTimer>, pilot: Pilot?, now: Long): TimerWidgetFace {
    if (pilot == null) return TimerWidgetFace("Timers", "Open Echelon and choose who is flying", null, "", false, null, "", TimerWidgetAction.None, null)
    val board = TimerBoard.of(timers, now)
    val shown = pipTarget(timers, pilot, now) ?: board.active.firstOrNull()
    if (shown == null) {
        val quick = QuickTimer.of(timers, pilot, TimerKind.Mining)
        return TimerWidgetFace(TimerKind.Mining.title, "No timer running", null, clock(quick.durationMs), false, null, "", TimerWidgetAction.StartCycle, null)
    }
    val running = shown.pausedAt == null
    val mine = shown.ownedBy(pilot)
    val owner = Pilot.of(shown.owner)?.takeIf { !mine }?.displayName
    val others = board.active.size - 1
    return TimerWidgetFace(
        title = shown.label.ifBlank { TimerKind.of(shown.kind).title },
        state = listOfNotNull(owner, if (running) "Running" else "Paused").joinToString(" · "),
        endsAt = if (running) shown.endsAt else null,
        time = clock(shown.remaining(now)),
        paused = !running,
        progress = if (running) progressOf(shown.startedAt, shown.endsAt, now) else null,
        more = if (others > 0) "+$others" else "",
        action = when {
            !mine -> TimerWidgetAction.StartCycle
            running -> TimerWidgetAction.Pause
            else -> TimerWidgetAction.Resume
        },
        timerId = shown.id,
    )
}
