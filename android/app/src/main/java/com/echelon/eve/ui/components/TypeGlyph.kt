package com.echelon.eve.ui.components

/**
 * The letter a type tile shows without its picture: the name's initial, or null for a line cube when the name isn't
 * known yet, is only the "Type 123" placeholder screens use for an unresolved name, or starts with a figure ("150mm …"
 * would read as a count).
 */
internal fun typeGlyphInitial(name: String?): Char? =
    name?.trim()?.takeUnless { PLACEHOLDER.matches(it) }?.firstOrNull()?.takeIf { it.isLetter() }?.uppercaseChar()

private val PLACEHOLDER = Regex("""Type \d+""")
