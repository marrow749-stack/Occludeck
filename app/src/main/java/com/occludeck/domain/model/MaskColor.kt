package com.occludeck.domain.model

enum class MaskColor(
    val displayName: String,
    val argbHex: Long
) {
    CORAL("Coral", 0xFFE11D48),
    COBALT("Cobalt", 0xFF0E6BA8),
    TEAL("Teal", 0xFF0D9488),
    AMBER("Amber", 0xFFD97706),
    VIOLET("Violet", 0xFF7C3AED),
    INDIGO("Indigo", 0xFF4F46E5);

    fun next(): MaskColor {
        val values = entries
        return values[(ordinal + 1) % values.size]
    }

    companion object {
        fun fromNameOrDefault(name: String?): MaskColor {
            return entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: CORAL
        }
    }
}
