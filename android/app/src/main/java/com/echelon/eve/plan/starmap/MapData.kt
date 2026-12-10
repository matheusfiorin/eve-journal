package com.echelon.eve.plan.starmap

import com.echelon.eve.AppContainer
import com.echelon.eve.core.api.await
import com.echelon.eve.core.esi.EveNames
import com.echelon.eve.core.map.MapLive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import java.util.WeakHashMap
import kotlin.coroutines.cancellation.CancellationException

private val lives = WeakHashMap<AppContainer, MapLive>()

/** The Star map's live feeds for this app: one [MapLive] over the planner bridge, so its 10-minute cache is shared. */
val AppContainer.mapLive: MapLive get() = synchronized(lives) { lives.getOrPut(this) { MapLive(planners, { path -> esiText(this, path) }) } }

/** One public ESI list as text, or null when ESI didn't answer (MapLive then names the feed as failed). */
private suspend fun esiText(c: AppContainer, path: String): String? = try {
    val url = EveNames.ESI.toHttpUrl().newBuilder().addPathSegments(path).addPathSegment("").addQueryParameter("compatibility_date", EveNames.COMPAT).build()
    c.http.newCall(Request.Builder().url(url).build()).await().use { r -> if (r.isSuccessful) r.body.string() else null }
} catch (e: CancellationException) { throw e } catch (_: Exception) { null }
