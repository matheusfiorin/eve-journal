package com.echelon.eve.nav

import com.echelon.eve.BuildConfig
import com.echelon.eve.corp.CorpFeature
import com.echelon.eve.fly.FlyFeature
import com.echelon.eve.plan.PlanFeature

/** The registration line: every feature package's entry point. Add yours here, once. */
object Features {
    val all: List<Feature> = listOf(PlanFeature, FlyFeature, CorpFeature)

    /**
     * The `chain` feature (S06: the wormhole chain). Hidden unless this is a debug build or the settings toggle ([toggle], Prefs.chainEnabled)
     * is on; it is switched on for both pilots at M2 by making [enabled] return true.
     */
    object Chain {
        fun enabled(debug: Boolean = BuildConfig.DEBUG, toggle: Boolean = false): Boolean = debug || toggle
    }
}
