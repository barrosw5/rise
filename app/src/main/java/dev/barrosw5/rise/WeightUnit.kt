package dev.barrosw5.rise

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

// The unit weights are shown and typed in. Rust and the database always keep whole grams, so
// changing the unit never changes a saved value: only the way it is written on the screen.
enum class WeightUnit(val code: String, val gramsPerUnit: Double) {
    KG("kg", 1000.0),
    LB("lb", 453.59237);

    companion object {
        // Unknown or missing text falls back to kg
        fun fromCode(code: String?): WeightUnit = entries.firstOrNull { it.code == code } ?: KG
    }
}

// The unit in use right now. It is Compose state, so every screen that reads it (through the
// functions below) is drawn again when the user changes it in the Profile.
// SettingsRepository is the only one that writes it.
object Units {
    var weight by mutableStateOf(WeightUnit.KG)
}

// 22500 grams -> 22.5 (kg) or 49.6 (lb)
fun gramsToUnit(grams: Double): Double = grams / Units.weight.gramsPerUnit

// 22.5 (kg) -> 22500 grams
fun unitToGrams(value: Double): Long = Math.round(value * Units.weight.gramsPerUnit)

// Text for a number field: 22500 -> "22,5" (kg) or "49,6" (lb)
fun weightFieldText(grams: UInt): String = formatNumber(gramsToUnit(grams.toDouble()))

// 72500 grams -> "72,5 kg" (one decimal)
fun formatWeight(grams: UInt): String =
    formatNumber(Math.round(gramsToUnit(grams.toDouble()) * 10) / 10.0) + " " + Units.weight.code

// A difference of grams, with a sign: 1500 -> "+1,5 kg"
fun formatWeightChange(gramsDelta: Long): String {
    val change = Math.round(gramsToUnit(gramsDelta.toDouble()) * 10) / 10.0
    return (if (change > 0) "+" else "") + formatNumber(change) + " " + Units.weight.code
}

// Volume arrives from Rust in kg: 850 -> "850 kg"; 12340 -> "12,3 t". In lb: "850 lb", "27,2k lb".
fun formatVolume(kg: Long): String = when (Units.weight) {
    WeightUnit.KG ->
        if (kg < 10_000) "$kg kg" else formatNumber(Math.round(kg / 100.0) / 10.0) + " t"
    WeightUnit.LB -> {
        val lb = kg * 1000.0 / WeightUnit.LB.gramsPerUnit
        if (lb < 10_000) "${Math.round(lb)} lb" else formatNumber(Math.round(lb / 100.0) / 10.0) + "k lb"
    }
}
