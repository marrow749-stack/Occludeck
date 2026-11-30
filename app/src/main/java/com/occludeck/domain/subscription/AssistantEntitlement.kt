package com.occludeck.domain.subscription

import java.util.Locale

enum class SubscriptionPlan(
    val productId: String,
    val title: String,
    val priceRupees: Int,
    val billingCycleLabel: String,
    val badge: String? = null,
    val savingsNote: String? = null
) {
    MONTHLY(
        productId = "occludeck_pro_monthly",
        title = "Monthly Pro",
        priceRupees = 99,
        billingCycleLabel = "/month"
    ),
    YEARLY(
        productId = "occludeck_pro_yearly",
        title = "Yearly Pro",
        priceRupees = 799,
        billingCycleLabel = "/year",
        badge = "Best Value",
        savingsNote = "Save ₹389 • Equivalent to ₹66.58/month"
    );

    val defaultFormattedPrice: String
        get() = "₹$priceRupees"

    companion object {
        fun fromProductId(productId: String?): SubscriptionPlan? {
            if (productId.isNullOrBlank()) return null
            return entries.firstOrNull { it.productId == productId }
        }
    }
}

enum class EntitlementAccessStatus {
    ADMIN_LIFETIME,
    PRO_SUBSCRIBED,
    TRIAL_NOT_STARTED,
    TRIAL_ACTIVE,
    TRIAL_EXPIRED
}

data class EntitlementRecord(
    val trialStartedAtMs: Long? = null,
    val maxSeenEpochMs: Long? = null,
    val activeProductId: String? = null,
    val verifiedAdminEmail: String? = null,
    val integrityValid: Boolean = true
)

data class AssistantEntitlementState(
    val accessStatus: EntitlementAccessStatus = EntitlementAccessStatus.TRIAL_NOT_STARTED,
    val activePlan: SubscriptionPlan? = null,
    val verifiedAdminEmail: String? = null,
    val trialStartedAtMs: Long? = null,
    val trialEndsAtMs: Long? = null,
    val remainingTrialMs: Long = AssistantEntitlementEvaluator.TRIAL_DURATION_MS,
    val clockTamperDetected: Boolean = false
) {
    val hasAssistantAccess: Boolean
        get() = accessStatus != EntitlementAccessStatus.TRIAL_EXPIRED

    val isAdminLifetime: Boolean
        get() = accessStatus == EntitlementAccessStatus.ADMIN_LIFETIME

    val isProActive: Boolean
        get() = accessStatus == EntitlementAccessStatus.PRO_SUBSCRIBED ||
            accessStatus == EntitlementAccessStatus.ADMIN_LIFETIME

    val isTrialActive: Boolean
        get() = accessStatus == EntitlementAccessStatus.TRIAL_ACTIVE

    val isTrialNotStarted: Boolean
        get() = accessStatus == EntitlementAccessStatus.TRIAL_NOT_STARTED

    val isTrialExpired: Boolean
        get() = accessStatus == EntitlementAccessStatus.TRIAL_EXPIRED

    val remainingTrialFormatted: String
        get() = AssistantEntitlementEvaluator.formatRemainingDuration(remainingTrialMs)
}

object AssistantEntitlementEvaluator {
    const val ADMIN_EMAIL = "marrow749@gmail.com"
    const val SUPPORT_EMAIL = "marrow749@gmail.com"
    const val TRIAL_DAYS = 3L
    const val TRIAL_DURATION_MS = TRIAL_DAYS * 24L * 60L * 60L * 1000L
    const val CLOCK_ROLLBACK_TOLERANCE_MS = 60_000L

    fun isAuthorizedAdminEmail(email: String?): Boolean {
        return !email.isNullOrBlank() && email.trim().equals(ADMIN_EMAIL, ignoreCase = true)
    }

    fun computeYearlySavingsRupees(): Int {
        return (SubscriptionPlan.MONTHLY.priceRupees * 12) - SubscriptionPlan.YEARLY.priceRupees
    }

    fun computeYearlyMonthlyEquivalent(): String {
        val monthlyEq = SubscriptionPlan.YEARLY.priceRupees / 12.0
        return String.format(Locale.US, "%.2f", monthlyEq)
    }

    fun evaluate(record: EntitlementRecord, nowEpochMs: Long): AssistantEntitlementState {
        if (!record.integrityValid) {
            return AssistantEntitlementState(
                accessStatus = EntitlementAccessStatus.TRIAL_EXPIRED,
                remainingTrialMs = 0L,
                clockTamperDetected = true
            )
        }

        if (isAuthorizedAdminEmail(record.verifiedAdminEmail)) {
            return AssistantEntitlementState(
                accessStatus = EntitlementAccessStatus.ADMIN_LIFETIME,
                verifiedAdminEmail = record.verifiedAdminEmail?.trim()?.lowercase(Locale.US),
                trialStartedAtMs = record.trialStartedAtMs,
                trialEndsAtMs = record.trialStartedAtMs?.plus(TRIAL_DURATION_MS),
                remainingTrialMs = 0L
            )
        }

        val subscribedPlan = SubscriptionPlan.fromProductId(record.activeProductId)
        if (subscribedPlan != null) {
            return AssistantEntitlementState(
                accessStatus = EntitlementAccessStatus.PRO_SUBSCRIBED,
                activePlan = subscribedPlan,
                trialStartedAtMs = record.trialStartedAtMs,
                trialEndsAtMs = record.trialStartedAtMs?.plus(TRIAL_DURATION_MS),
                remainingTrialMs = 0L
            )
        }

        val trialStart = record.trialStartedAtMs
        if (trialStart == null) {
            return AssistantEntitlementState(
                accessStatus = EntitlementAccessStatus.TRIAL_NOT_STARTED,
                remainingTrialMs = TRIAL_DURATION_MS
            )
        }

        val baselineMaxSeen = maxOf(trialStart, record.maxSeenEpochMs ?: trialStart)
        val clockRolledBack = nowEpochMs + CLOCK_ROLLBACK_TOLERANCE_MS < baselineMaxSeen
        val effectiveNow = maxOf(nowEpochMs, baselineMaxSeen)
        val elapsed = (effectiveNow - trialStart).coerceAtLeast(0L)
        val remaining = (TRIAL_DURATION_MS - elapsed).coerceAtLeast(0L)
        val trialEnd = trialStart + TRIAL_DURATION_MS

        return if (remaining > 0L) {
            AssistantEntitlementState(
                accessStatus = EntitlementAccessStatus.TRIAL_ACTIVE,
                trialStartedAtMs = trialStart,
                trialEndsAtMs = trialEnd,
                remainingTrialMs = remaining,
                clockTamperDetected = clockRolledBack
            )
        } else {
            AssistantEntitlementState(
                accessStatus = EntitlementAccessStatus.TRIAL_EXPIRED,
                trialStartedAtMs = trialStart,
                trialEndsAtMs = trialEnd,
                remainingTrialMs = 0L,
                clockTamperDetected = clockRolledBack
            )
        }
    }

    fun formatRemainingDuration(remainingMs: Long): String {
        if (remainingMs <= 0L) return "Expired"
        val totalMinutes = (remainingMs / 60_000L).coerceAtLeast(0L)
        if (totalMinutes < 1L) return "< 1m left"
        val days = totalMinutes / (24L * 60L)
        val hours = (totalMinutes % (24L * 60L)) / 60L
        val minutes = totalMinutes % 60L
        return when {
            days > 0L -> "${days}d ${hours}h left"
            hours > 0L -> "${hours}h ${minutes}m left"
            else -> "${minutes}m left"
        }
    }
}
