package com.prippi.stream

internal fun displayMediaType(value: String): String = when (value.lowercase()) {
    "tvshow", "tv", "series", "serie" -> "Serie TV"
    "movie", "film" -> "Film"
    "episode" -> "Episodio"
    "season" -> "Stagione"
    else -> value.replaceFirstChar { it.uppercase() }
}

internal fun imageBudgetMb(heapMb: Int, profile: DeviceProfile): Int = when {
    profile.isLowPower -> (heapMb / 16).coerceIn(6, 16)
    profile.isTelevision -> (heapMb / 10).coerceIn(16, 48)
    else -> (heapMb / 6).coerceIn(16, 80)
}

internal fun adjacentRow(rows: List<HomeRow>, from: Int, step: Int): Int? {
    if (step != 1 && step != -1) return null
    var next = from + step
    while (next in rows.indices && rows[next].items.isEmpty()) next += step
    return next.takeIf { it in rows.indices }
}
