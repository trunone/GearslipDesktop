package com.github.trunone.gearslipdesktop

/**
 * Picks an offered video configuration by resolution name. A driver's chosen car option wins
 * over a matched vehicle profile; null means neither matched and the caller picks automatically.
 */
internal fun chooseVideoConfigIndex(
    offered: List<Int>,
    resolutionName: (Int) -> String?,
    preferredResolution: String?,
    profileResolution: String?,
): Int? {
    fun match(target: String?): Int? = target
        ?.takeIf { it.isNotBlank() }
        ?.let { want -> offered.firstOrNull { resolutionName(it) == want } }
    return match(preferredResolution) ?: match(profileResolution)
}
