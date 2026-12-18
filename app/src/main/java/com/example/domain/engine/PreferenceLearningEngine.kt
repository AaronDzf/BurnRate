package com.example.domain.engine

import com.example.domain.model.LearnedBrandSuggestion
import com.example.domain.model.UserPreferences

object PreferenceLearningEngine {

    private val knownChains = listOf(
        "Costco" to listOf("costco"),
        "Shell" to listOf("shell"),
        "Petro-Canada" to listOf("petro-canada", "petro canada", "petrocanada"),
        "Esso" to listOf("esso", "circle k esso"),
        "Mobil" to listOf("mobil"),
        "Canadian Tire" to listOf("canadian tire", "gas+"),
        "Pioneer" to listOf("pioneer"),
        "Ultramar" to listOf("ultramar"),
        "Chevron" to listOf("chevron"),
        "BP" to listOf("bp ", "bp gas"),
        "Exxon" to listOf("exxon"),
        "Sunoco" to listOf("sunoco"),
        "7-Eleven" to listOf("7-eleven", "7 eleven", "7eleven"),
        "Pemex" to listOf("pemex"),
        "TotalEnergies" to listOf("totalenergies", "total energies")
    )

    fun normalizeStationBrand(rawStationName: String): String {
        val cleaned = rawStationName.trim()
        if (cleaned.isEmpty()) return ""
        val lower = cleaned.lowercase()
        val matched = knownChains.firstOrNull { (_, tokens) ->
            tokens.any { token -> lower.contains(token) }
        }
        if (matched != null) return matched.first

        // Fallback: take first 1-2 clean alphabetical words without store numbers (#1234)
        val stripped = cleaned
            .replace(Regex("#\\d+"), "")
            .replace(Regex("\\d+"), "")
            .trim()
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
            .take(2)
            .joinToString(" ")
        return stripped.take(40)
    }

    /**
     * Records a user fill-up or explicit station selection, updates brand frequency counts,
     * and detects when a user strongly favors a specific chain (e.g., >= 2 fills & >= 55% share).
     */
    fun recordStationInteraction(
        prefs: UserPreferences,
        rawStationName: String
    ): Pair<UserPreferences, LearnedBrandSuggestion?> {
        val brand = normalizeStationBrand(rawStationName)
        if (brand.isBlank()) return prefs to null

        val mutableCounts = prefs.brandFillCounts.toMutableMap()
        val newCount = (mutableCounts[brand] ?: 0L) + 1L
        mutableCounts[brand] = newCount

        // Keep map bounded under 30 entries to respect Firestore rules
        val boundedCounts = if (mutableCounts.size > 25) {
            mutableCounts.entries
                .sortedByDescending { it.value }
                .take(25)
                .associate { it.key to it.value }
        } else {
            mutableCounts.toMap()
        }

        val totalFills = boundedCounts.values.sum().coerceAtLeast(1L)
        val share = newCount.toDouble() / totalFills.toDouble()
        val shouldSuggest = newCount >= 2L && share >= 0.55 && !prefs.pinnedStationBrands.contains(brand)

        val updatedPrefs = prefs.copy(brandFillCounts = boundedCounts)
        val suggestion = if (shouldSuggest) LearnedBrandSuggestion(brand, newCount) else null
        return updatedPrefs to suggestion
    }
}
