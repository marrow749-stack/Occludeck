package com.occludeck.domain.subscription

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistantEntitlementEvaluatorTest {

    @Test
    fun untouchedRecordStartsWithThreeDayTrialReady() {
        val state = AssistantEntitlementEvaluator.evaluate(
            record = EntitlementRecord(),
            nowEpochMs = 1_000_000L
        )
        assertEquals(EntitlementAccessStatus.TRIAL_NOT_STARTED, state.accessStatus)
        assertTrue(state.hasAssistantAccess)
        assertTrue(state.isTrialNotStarted)
        assertEquals(AssistantEntitlementEvaluator.TRIAL_DURATION_MS, state.remainingTrialMs)
    }

    @Test
    fun activeTrialGrantsAccessBeforeThreeDaysAndLocksAtExpiry() {
        val start = 1_700_000_000_000L
        val twoDaysLater = start + (2L * 24L * 60L * 60L * 1000L)
        val almostExpired = start + AssistantEntitlementEvaluator.TRIAL_DURATION_MS - 1_000L
        val exactlyExpired = start + AssistantEntitlementEvaluator.TRIAL_DURATION_MS

        val activeState = AssistantEntitlementEvaluator.evaluate(
            record = EntitlementRecord(trialStartedAtMs = start, maxSeenEpochMs = twoDaysLater),
            nowEpochMs = twoDaysLater
        )
        assertEquals(EntitlementAccessStatus.TRIAL_ACTIVE, activeState.accessStatus)
        assertTrue(activeState.hasAssistantAccess)
        assertTrue(activeState.isTrialActive)
        assertFalse(activeState.isTrialExpired)

        val lastSecondState = AssistantEntitlementEvaluator.evaluate(
            record = EntitlementRecord(trialStartedAtMs = start, maxSeenEpochMs = almostExpired),
            nowEpochMs = almostExpired
        )
        assertTrue(lastSecondState.hasAssistantAccess)

        val expiredState = AssistantEntitlementEvaluator.evaluate(
            record = EntitlementRecord(trialStartedAtMs = start, maxSeenEpochMs = exactlyExpired),
            nowEpochMs = exactlyExpired
        )
        assertEquals(EntitlementAccessStatus.TRIAL_EXPIRED, expiredState.accessStatus)
        assertFalse(expiredState.hasAssistantAccess)
        assertTrue(expiredState.isTrialExpired)
        assertEquals(0L, expiredState.remainingTrialMs)
    }

    @Test
    fun clockRollbackAfterTrialExpiryDoesNotRestoreTrialAccess() {
        val start = 1_700_000_000_000L
        val fourDaysLater = start + (4L * 24L * 60L * 60L * 1000L)
        val rolledBackToDayOne = start + (1L * 24L * 60L * 60L * 1000L)

        val state = AssistantEntitlementEvaluator.evaluate(
            record = EntitlementRecord(
                trialStartedAtMs = start,
                maxSeenEpochMs = fourDaysLater
            ),
            nowEpochMs = rolledBackToDayOne
        )
        assertEquals(EntitlementAccessStatus.TRIAL_EXPIRED, state.accessStatus)
        assertFalse(state.hasAssistantAccess)
        assertTrue(state.clockTamperDetected)
    }

    @Test
    fun activeMonthlyAndYearlySubscriptionsUnlockAfterTrialEnds() {
        val start = 1_700_000_000_000L
        val tenDaysLater = start + (10L * 24L * 60L * 60L * 1000L)

        val monthly = AssistantEntitlementEvaluator.evaluate(
            record = EntitlementRecord(
                trialStartedAtMs = start,
                maxSeenEpochMs = tenDaysLater,
                activeProductId = SubscriptionPlan.MONTHLY.productId
            ),
            nowEpochMs = tenDaysLater
        )
        assertEquals(EntitlementAccessStatus.PRO_SUBSCRIBED, monthly.accessStatus)
        assertEquals(SubscriptionPlan.MONTHLY, monthly.activePlan)
        assertTrue(monthly.hasAssistantAccess)
        assertTrue(monthly.isProActive)

        val yearly = AssistantEntitlementEvaluator.evaluate(
            record = EntitlementRecord(
                trialStartedAtMs = start,
                maxSeenEpochMs = tenDaysLater,
                activeProductId = SubscriptionPlan.YEARLY.productId
            ),
            nowEpochMs = tenDaysLater
        )
        assertEquals(EntitlementAccessStatus.PRO_SUBSCRIBED, yearly.accessStatus)
        assertEquals(SubscriptionPlan.YEARLY, yearly.activePlan)
        assertTrue(yearly.hasAssistantAccess)
        assertTrue(yearly.isProActive)
    }

    @Test
    fun verifiedAdminEmailGrantsLifetimeFreeAccessAndRejectsOtherEmails() {
        val start = 1_700_000_000_000L
        val hundredDaysLater = start + (100L * 24L * 60L * 60L * 1000L)

        assertTrue(AssistantEntitlementEvaluator.isAuthorizedAdminEmail("marrow749@gmail.com"))
        assertTrue(AssistantEntitlementEvaluator.isAuthorizedAdminEmail("  MARROW749@gmail.com "))
        assertFalse(AssistantEntitlementEvaluator.isAuthorizedAdminEmail("other@gmail.com"))
        assertFalse(AssistantEntitlementEvaluator.isAuthorizedAdminEmail(null))

        val adminState = AssistantEntitlementEvaluator.evaluate(
            record = EntitlementRecord(
                trialStartedAtMs = start,
                maxSeenEpochMs = hundredDaysLater,
                verifiedAdminEmail = "Marrow749@gmail.com"
            ),
            nowEpochMs = hundredDaysLater
        )
        assertEquals(EntitlementAccessStatus.ADMIN_LIFETIME, adminState.accessStatus)
        assertTrue(adminState.hasAssistantAccess)
        assertTrue(adminState.isAdminLifetime)
        assertTrue(adminState.isProActive)

        val unauthorizedState = AssistantEntitlementEvaluator.evaluate(
            record = EntitlementRecord(
                trialStartedAtMs = start,
                maxSeenEpochMs = hundredDaysLater,
                verifiedAdminEmail = "someoneelse@gmail.com"
            ),
            nowEpochMs = hundredDaysLater
        )
        assertEquals(EntitlementAccessStatus.TRIAL_EXPIRED, unauthorizedState.accessStatus)
        assertFalse(unauthorizedState.hasAssistantAccess)
        assertFalse(unauthorizedState.isAdminLifetime)
    }

    @Test
    fun invalidIntegritySealLocksAssistantAccess() {
        val state = AssistantEntitlementEvaluator.evaluate(
            record = EntitlementRecord(
                verifiedAdminEmail = AssistantEntitlementEvaluator.ADMIN_EMAIL,
                activeProductId = SubscriptionPlan.YEARLY.productId,
                integrityValid = false
            ),
            nowEpochMs = 1_700_000_000_000L
        )
        assertEquals(EntitlementAccessStatus.TRIAL_EXPIRED, state.accessStatus)
        assertFalse(state.hasAssistantAccess)
        assertFalse(state.isAdminLifetime)
    }

    @Test
    fun yearlyPlanPricingAndSavingsMathMatchesSpec() {
        assertEquals(99, SubscriptionPlan.MONTHLY.priceRupees)
        assertEquals(799, SubscriptionPlan.YEARLY.priceRupees)
        assertEquals(389, AssistantEntitlementEvaluator.computeYearlySavingsRupees())
        assertEquals("66.58", AssistantEntitlementEvaluator.computeYearlyMonthlyEquivalent())
    }
}
