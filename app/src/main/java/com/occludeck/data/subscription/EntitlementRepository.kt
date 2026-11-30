package com.occludeck.data.subscription

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.occludeck.domain.subscription.AssistantEntitlementEvaluator
import com.occludeck.domain.subscription.AssistantEntitlementState
import com.occludeck.domain.subscription.EntitlementRecord
import com.occludeck.domain.subscription.SubscriptionPlan
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.MessageDigest
import java.util.Locale
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey

/**
 * Persists and verifies Assistant Ball 3-day trial, Play subscription, and verified admin
 * entitlements using an Android Keystore HMAC-SHA256 seal to protect against local tampering.
 */
class EntitlementRepository(
    context: Context,
    private val nowEpochMsProvider: () -> Long = { System.currentTimeMillis() }
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()

    private val _state = MutableStateFlow(readAndEvaluateLocked(updateMaxSeen = true))
    val state: StateFlow<AssistantEntitlementState> = _state.asStateFlow()

    fun refreshState(): AssistantEntitlementState {
        synchronized(lock) {
            val evaluated = readAndEvaluateLocked(updateMaxSeen = true)
            _state.value = evaluated
            return evaluated
        }
    }

    /**
     * Starts the 3-day free trial if it hasn't started yet and no Pro/Admin entitlement exists.
     */
    fun ensureTrialStartedIfNeeded(): AssistantEntitlementState {
        synchronized(lock) {
            val record = readRecordLocked()
            val now = nowEpochMsProvider()
            if (record.integrityValid &&
                record.trialStartedAtMs == null &&
                !AssistantEntitlementEvaluator.isAuthorizedAdminEmail(record.verifiedAdminEmail) &&
                SubscriptionPlan.fromProductId(record.activeProductId) == null
            ) {
                val updated = record.copy(
                    trialStartedAtMs = now,
                    maxSeenEpochMs = maxOf(now, record.maxSeenEpochMs ?: now)
                )
                writeRecordLocked(updated)
            }
            val evaluated = readAndEvaluateLocked(updateMaxSeen = true)
            _state.value = evaluated
            return evaluated
        }
    }

    fun updatePlaySubscriptionProduct(productId: String?) {
        synchronized(lock) {
            val current = readRecordLocked()
            val normalizedProduct = SubscriptionPlan.fromProductId(productId)?.productId
            if (!current.integrityValid && normalizedProduct == null) {
                _state.value = AssistantEntitlementEvaluator.evaluate(current, nowEpochMsProvider())
                return
            }
            val base = if (current.integrityValid) current else EntitlementRecord()
            val updated = base.copy(activeProductId = normalizedProduct)
            writeRecordLocked(updated)
            _state.value = AssistantEntitlementEvaluator.evaluate(updated, nowEpochMsProvider())
        }
    }

    /**
     * Grants lifetime admin access only when Android's system account verification confirms
     * an authenticated Google account matching [AssistantEntitlementEvaluator.ADMIN_EMAIL].
     */
    fun grantVerifiedAdmin(verifiedAccountName: String?, accountType: String?): Boolean {
        if (accountType != GOOGLE_ACCOUNT_TYPE) return false
        if (!AssistantEntitlementEvaluator.isAuthorizedAdminEmail(verifiedAccountName)) return false

        synchronized(lock) {
            val current = readRecordLocked()
            val base = if (current.integrityValid) current else EntitlementRecord()
            val normalizedEmail = verifiedAccountName!!.trim().lowercase(Locale.US)
            val updated = base.copy(
                verifiedAdminEmail = normalizedEmail,
                maxSeenEpochMs = maxOf(nowEpochMsProvider(), base.maxSeenEpochMs ?: 0L)
            )
            writeRecordLocked(updated)
            _state.value = AssistantEntitlementEvaluator.evaluate(updated, nowEpochMsProvider())
            return true
        }
    }

    fun revokeAdminAccess() {
        synchronized(lock) {
            val current = readRecordLocked()
            if (!current.integrityValid) return
            val updated = current.copy(verifiedAdminEmail = null)
            writeRecordLocked(updated)
            _state.value = AssistantEntitlementEvaluator.evaluate(updated, nowEpochMsProvider())
        }
    }

    private fun readAndEvaluateLocked(updateMaxSeen: Boolean): AssistantEntitlementState {
        val record = readRecordLocked()
        val now = nowEpochMsProvider()
        if (updateMaxSeen && record.integrityValid && record.trialStartedAtMs != null) {
            val prevMax = record.maxSeenEpochMs ?: record.trialStartedAtMs
            if (now > prevMax) {
                val updated = record.copy(maxSeenEpochMs = now)
                writeRecordLocked(updated)
                return AssistantEntitlementEvaluator.evaluate(updated, now)
            }
        }
        return AssistantEntitlementEvaluator.evaluate(record, now)
    }

    private fun readRecordLocked(): EntitlementRecord {
        val hasAnyData = prefs.contains(KEY_TRIAL_START_MS) ||
            prefs.contains(KEY_MAX_SEEN_MS) ||
            prefs.contains(KEY_ACTIVE_PRODUCT_ID) ||
            prefs.contains(KEY_ADMIN_EMAIL) ||
            prefs.contains(KEY_HMAC_SIG)

        if (!hasAnyData) {
            return EntitlementRecord(integrityValid = true)
        }

        val trialStart = if (prefs.contains(KEY_TRIAL_START_MS)) prefs.getLong(KEY_TRIAL_START_MS, -1L).takeIf { it > 0L } else null
        val maxSeen = if (prefs.contains(KEY_MAX_SEEN_MS)) prefs.getLong(KEY_MAX_SEEN_MS, -1L).takeIf { it > 0L } else null
        val productId = prefs.getString(KEY_ACTIVE_PRODUCT_ID, null)
        val adminEmail = prefs.getString(KEY_ADMIN_EMAIL, null)
        val storedSig = prefs.getString(KEY_HMAC_SIG, null)

        val candidate = EntitlementRecord(
            trialStartedAtMs = trialStart,
            maxSeenEpochMs = maxSeen,
            activeProductId = productId,
            verifiedAdminEmail = adminEmail,
            integrityValid = true
        )
        val expectedSig = computeHmacBase64(canonicalPayload(candidate))
        val valid = storedSig != null && expectedSig != null && MessageDigest.isEqual(
            storedSig.toByteArray(StandardCharsets.UTF_8),
            expectedSig.toByteArray(StandardCharsets.UTF_8)
        )
        return candidate.copy(integrityValid = valid)
    }

    private fun writeRecordLocked(record: EntitlementRecord) {
        val signature = computeHmacBase64(canonicalPayload(record)) ?: return
        prefs.edit().apply {
            if (record.trialStartedAtMs != null) {
                putLong(KEY_TRIAL_START_MS, record.trialStartedAtMs)
            } else {
                remove(KEY_TRIAL_START_MS)
            }
            if (record.maxSeenEpochMs != null) {
                putLong(KEY_MAX_SEEN_MS, record.maxSeenEpochMs)
            } else {
                remove(KEY_MAX_SEEN_MS)
            }
            if (!record.activeProductId.isNullOrBlank()) {
                putString(KEY_ACTIVE_PRODUCT_ID, record.activeProductId)
            } else {
                remove(KEY_ACTIVE_PRODUCT_ID)
            }
            if (!record.verifiedAdminEmail.isNullOrBlank()) {
                putString(KEY_ADMIN_EMAIL, record.verifiedAdminEmail)
            } else {
                remove(KEY_ADMIN_EMAIL)
            }
            putString(KEY_HMAC_SIG, signature)
        }.apply()
    }

    private fun canonicalPayload(record: EntitlementRecord): String {
        return "v1|${record.trialStartedAtMs ?: ""}|${record.maxSeenEpochMs ?: ""}|${record.activeProductId ?: ""}|${record.verifiedAdminEmail ?: ""}"
    }

    private fun computeHmacBase64(payload: String): String? {
        return runCatching {
            val secretKey = getOrCreateHmacKey()
            val mac = Mac.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256)
            mac.init(secretKey)
            val digest = mac.doFinal(payload.toByteArray(StandardCharsets.UTF_8))
            Base64.encodeToString(digest, Base64.NO_WRAP)
        }.getOrNull()
    }

    private fun getOrCreateHmacKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEYSTORE_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_HMAC_SHA256,
            ANDROID_KEYSTORE
        )
        val spec = KeyGenParameterSpec.Builder(
            KEYSTORE_ALIAS,
            KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY
        ).build()
        generator.init(spec)
        return generator.generateKey()
    }

    companion object {
        const val GOOGLE_ACCOUNT_TYPE = "com.google"
        private const val PREFS_NAME = "occludeck_entitlements"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEYSTORE_ALIAS = "occludeck_entitlement_hmac_v1"

        private const val KEY_TRIAL_START_MS = "trial_start_ms"
        private const val KEY_MAX_SEEN_MS = "max_seen_ms"
        private const val KEY_ACTIVE_PRODUCT_ID = "active_product_id"
        private const val KEY_ADMIN_EMAIL = "verified_admin_email"
        private const val KEY_HMAC_SIG = "entitlement_sig"
    }
}
