package com.echelon.eve.core.nextup

// How a Next up row reads aloud, shared by the Plan tab's list and the Cockpit's line so TalkBack says both the same way.

/** A row's number as said aloud: "1/2" reads "1 of 2", and a unit's slash "per" ("ISK/day" → "ISK per day"). */
internal fun nextUpSpokenFigure(figure: String?, note: String?): String? {
    val f = figure?.trim()?.takeIf { it.isNotEmpty() }?.let { FRACTION.replace(it) { m -> "${m.groupValues[1]} of ${m.groupValues[2]}" } }
    val n = note?.trim()?.takeIf { it.isNotEmpty() }?.replace(Regex("""\s*/\s*"""), " per ")
    return listOfNotNull(f, n).joinToString(" ").takeIf { it.isNotEmpty() }
}

private val FRACTION = Regex("""^(\d+)/(\d+)$""")

/** Sentences joined as TalkBack reads them: one full stop between each, none doubled, blanks dropped. */
internal fun nextUpSentences(vararg parts: String?): String =
    parts.mapNotNull { p -> p?.trim()?.trimEnd('.')?.trim()?.takeIf { it.isNotEmpty() } }
        .reduceOrNull { acc, p -> if (acc.last() in "?!…") "$acc $p" else "$acc. $p" }.orEmpty()
