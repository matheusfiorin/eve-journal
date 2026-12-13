package com.echelon.eve.core.nextup

import com.echelon.eve.AppContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.util.WeakHashMap
import kotlin.coroutines.cancellation.CancellationException

// Next up: the website Bridge's list of what to do now (nextup.js), run in the planner bundle as nextup.steps. The rows,
// their order and their words come from the website; the app only draws them and opens [NextUpOpen]. The models and
// the board live in core because two features draw them: Plan (the whole list) and Fly (the Cockpit's first row).

/** The app screen a row opens: [destination] is a [com.echelon.eve.nav.Destination] name, [key] a sub-screen on it, [arg] as a SubRoute takes it. */
@Serializable
data class NextUpOpen(val destination: String, val key: String, val arg: String? = null)

/** One row as nextup.js builds it; [kind] is alert, passive, active, training or together; [figure] with [note] is its number. */
@Serializable
data class NextUpStep(
    val kind: String,
    val act: String? = null,
    val label: String,
    val title: String,
    val why: String,
    val figure: String? = null,
    val note: String? = null,
    val button: String,
    val open: NextUpOpen? = null,
)

/** [pricing] is false while the market picks are not in yet: those rows are missing, not empty. */
@Serializable
data class NextUp(val steps: List<NextUpStep> = emptyList(), val pricing: Boolean = false)

/** Where the market stands for the picks: still loading, loaded, or failed with nothing to show. */
enum class NextUpMarket { Loading, Ready, Failed }

/**
 * What the Plan tab and the Cockpit draw. [loaded] is false until the first answer; [connected] is false when the flying
 * pilot ([pilot] names them, null with no pilot chosen) has no snapshot on this phone and shares nothing with the wing:
 * the rows the phone can still build show, and the list says to connect them for the rest. [market] says whether the missing picks are coming, or failed until the next refresh.
 */
data class NextUpState(
    val steps: List<NextUpStep> = emptyList(),
    val pricing: Boolean = false,
    val market: NextUpMarket = NextUpMarket.Loading,
    val connected: Boolean = true,
    val pilot: String? = null,
    val loaded: Boolean = false,
)

/**
 * The one Next up both tabs read. A feature that can build the list (Plan) [install]s its loader; anything that changes
 * an input calls [refresh]. The loader runs only while someone watches [state] (a screen on screen), once per change, the
 * newest change winning; a burst of changes inside [settle] ms runs it once. A failed load keeps the last list.
 */
class NextUpBoard(private val scope: CoroutineScope, private val settle: Long = 300) {
    private val _state = MutableStateFlow(NextUpState())
    val state: StateFlow<NextUpState> = _state.asStateFlow()
    private val version = MutableStateFlow(0)
    @Volatile private var loader: (suspend () -> NextUpState)? = null
    private var done = -1

    init {
        scope.launch {
            combine(version, _state.subscriptionCount.map { it > 0 }.distinctUntilChanged()) { v, watched -> v to watched }
                .filter { (v, watched) -> watched && v != done && loader != null }
                .collectLatest { (v, _) ->
                    delay(settle)
                    val load = loader ?: return@collectLatest
                    try {
                        _state.value = load()
                        done = v
                    } catch (e: CancellationException) { throw e } catch (_: Exception) {
                        // The last list stays; a first failure ends the loading as a failed market (a hint, not a
                        // skeleton that never resolves). The next change tries again.
                        _state.update { if (it.loaded) it else it.copy(loaded = true, market = NextUpMarket.Failed) }
                        done = v
                    }
                }
        }
    }

    /** Sets how the list is built (Plan's NextUpLoader) and asks for a first load. */
    fun install(load: suspend () -> NextUpState) { loader = load; refresh() }

    /** An input changed: load again the next time (or now, if a screen is watching). */
    fun refresh() = version.update { it + 1 }

    companion object {
        private val all = WeakHashMap<AppContainer, NextUpBoard>()
        fun of(c: AppContainer): NextUpBoard = synchronized(all) { all.getOrPut(c) { NextUpBoard(c.scope) } }
    }
}

/** The app's Next up: Plan fills it, Plan and Fly draw it. */
val AppContainer.nextUp: NextUpBoard get() = NextUpBoard.of(this)
