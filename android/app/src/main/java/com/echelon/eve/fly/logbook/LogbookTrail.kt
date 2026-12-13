package com.echelon.eve.fly.logbook

/**
 * Whether the Logbook list is under a screen of the Logbook. ScreenContext can open a screen and go back, but can't tell
 * what is underneath, so the list says so when it opens one of its own screens ([leavingList], with the route argument
 * it opens), and the screen it opened reads it once, when it first appears ([take], with its own argument), and keeps
 * the answer in its saved state. The editor passes it on to the entry it opens in its place after a save.
 *
 * The reading screen uses it after a delete: Back lands on the list, where the snackbar offers Undo, and when the list
 * isn't underneath (the entry came from a killmail's Add to journal, or from outside the app) it opens the list.
 * Pure, for tests.
 */
class LogbookTrail {
    private var next: String? = null

    /** The list (or an editor opened from it) is about to open the screen whose route argument is [arg]. */
    @Synchronized fun leavingList(arg: String?) { next = arg.orEmpty() }

    /** Whether the list opened the screen with argument [arg]; read once, as the screen first appears. */
    @Synchronized fun take(arg: String?): Boolean {
        val opened = next != null && next == arg.orEmpty()
        next = null
        return opened
    }

    companion object {
        /** The app's one trail: screens are opened and appear on the main thread, one at a time. */
        val shared = LogbookTrail()
    }
}
