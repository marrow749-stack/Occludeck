package com.occludeck.data.storage

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Persists whether the hidden Floating Assistant Ball has been permanently unlocked
 * via the Developer credit tap sequence in About Us.
 */
class AssistantUnlockPreferences(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _isUnlocked = MutableStateFlow(prefs.getBoolean(KEY_ASSISTANT_UNLOCKED, false))
    val isUnlocked: StateFlow<Boolean> = _isUnlocked.asStateFlow()

    fun isAssistantUnlocked(): Boolean = prefs.getBoolean(KEY_ASSISTANT_UNLOCKED, false)

    fun unlockPermanently() {
        prefs.edit().putBoolean(KEY_ASSISTANT_UNLOCKED, true).apply()
        _isUnlocked.value = true
    }

    companion object {
        private const val PREFS_NAME = "occludeck_preferences"
        private const val KEY_ASSISTANT_UNLOCKED = "assistant_ball_unlocked"
    }
}
