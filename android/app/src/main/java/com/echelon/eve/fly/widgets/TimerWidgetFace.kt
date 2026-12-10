package com.echelon.eve.fly.widgets

import com.echelon.eve.core.model.Pilot
import com.echelon.eve.core.wing.WingTimer
import com.echelon.eve.fly.cockpit.QuickTimer
import com.echelon.eve.fly.timers.TimerBoard
import com.echelon.eve.fly.timers.TimerKind
import com.echelon.eve.fly.timers.ownedBy
import com.echelon.eve.ui.format.clock

// What the 2×2 timer widget shows (TimerWidget draws it), worked out from plain data so TimerWidgetFaceTest pins it.

/** The widget's one button: pause or resume the flying pilot's own timer, or start the next mining cycle when nothing runs. */
enum class TimerWidgetAction { None, Pause, Resume, StartCycle }

/**
 * The 2×2 timer widget's face: one timer, big. [title] is the timer's name; [state] says whose it is and whether it runs;
 * [endsAt] is set while it runs (a ticking chronometer), else [time] is held still (paused: what is left; idle: the
 * mining cycle's length). [progress] (0..1) draws the thin line under a running timer; [more] counts the other timers
 * still going ("+2"); [timerId] is the shown timer's, for [action].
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
 * The timer the widget shows and how: the next one to end (the flying pilot's or the wingmate's, as the Timers screen
 * orders them: running first, soonest end first, then paused); with nothing going, the flying pilot's mining cycle,
 * ready to start at the length they last used. Only the owner's timers get Pause and Resume (the room lets only the
 * owner change a timer).
 */
fun timerWidgetFace(timers: Collection<WingTimer>, pilot: Pilot?, now: Long): TimerWidgetFace {
    if (pilot == null) return TimerWidgetFace("Timers", "Open Echelon and choose who is flying", null, "", false, null, "", TimerWidgetAction.None, null)
    val board = TimerBoard.of(timers, now)
    val shown = board.next ?: board.active.firstOrNull()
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
            !mine -> TimerWidgetAction.None
            running -> TimerWidgetAction.Pause
            else -> TimerWidgetAction.Resume
        },
        timerId = shown.id,
    )
}
