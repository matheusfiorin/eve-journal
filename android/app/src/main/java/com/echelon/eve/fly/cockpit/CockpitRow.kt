package com.echelon.eve.fly.cockpit

import com.echelon.eve.core.wing.WingTimer
import com.echelon.eve.fly.live.Whereabouts
import com.echelon.eve.nav.RowLive

/**
 * The cockpit's row on the Fly hub, so the hub itself is glanceable: where the flying pilot was last read ("Tama ·
 * docked") in place of the summary, and the next timer counting down on the right.
 */
fun cockpitRow(me: Whereabouts?, next: WingTimer?, now: Long): RowLive {
    val place = me?.systemName?.let { it + if (me.dockedAt != null) " · docked" else " · in space" }
    return if (next != null) RowLive.countdown(next.endsAt, now, supporting = place) else RowLive(supporting = place)
}
