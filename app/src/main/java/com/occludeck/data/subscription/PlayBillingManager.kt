package com.occludeck.data.subscription

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import com.android.billingclient.api.acknowledgePurchase
import com.android.billingclient.api.queryProductDetails
import com.android.billingclient.api.queryPurchasesAsync
import com.occludeck.domain.subscription.SubscriptionPlan
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/**
 * Manages Google Play Billing (v7.1.1) subscriptions for OccluDeck Pro
 * (Monthly ₹99 and Yearly ₹799).
 */
class PlayBillingManager(
    context: Context,
    private val entitlementRepository: EntitlementRepository
) : PurchasesUpdatedListener {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val billingClient: BillingClient = BillingClient.newBuilder(context.applicationContext)
        .setListener(this)
        .enablePendingPurchases(
            PendingPurchasesParams.newBuilder()
                .enableOneTimeProducts()
                .enablePrepaidPlans()
                .build()
        )
        .build()

    private val productDetailsCache = mutableMapOf<String, ProductDetails>()

    private val _formattedPrices = MutableStateFlow<Map<SubscriptionPlan, String>>(
        mapOf(
            SubscriptionPlan.MONTHLY to SubscriptionPlan.MONTHLY.defaultFormattedPrice,
            SubscriptionPlan.YEARLY to SubscriptionPlan.YEARLY.defaultFormattedPrice
        )
    )
    val formattedPrices: StateFlow<Map<SubscriptionPlan, String>> = _formattedPrices.asStateFlow()

    private val _isProcessingPurchase = MutableStateFlow(false)
    val isProcessingPurchase: StateFlow<Boolean> = _isProcessingPurchase.asStateFlow()

    private val _billingMessage = MutableStateFlow<String?>(null)
    val billingMessage: StateFlow<String?> = _billingMessage.asStateFlow()

    fun clearBillingMessage() {
        _billingMessage.value = null
    }

    fun connectAndSyncPurchases() {
        scope.launch {
            if (!ensureConnected()) return@launch
            queryProductDetailsInternal()
            syncActiveSubscriptionsInternal(notifyWhenEmpty = false)
        }
    }

    fun restorePurchases() {
        scope.launch {
            _isProcessingPurchase.value = true
            try {
                if (!ensureConnected()) {
                    _billingMessage.value = "Google Play Billing is unavailable on this build or device."
                    return@launch
                }
                syncActiveSubscriptionsInternal(notifyWhenEmpty = true)
            } finally {
                _isProcessingPurchase.value = false
            }
        }
    }

    fun launchSubscriptionPurchase(activity: Activity, plan: SubscriptionPlan) {
        scope.launch {
            _isProcessingPurchase.value = true
            try {
                if (!ensureConnected()) {
                    _billingMessage.value =
                        "Google Play Store billing is required for subscriptions (${plan.title} ${plan.defaultFormattedPrice}${plan.billingCycleLabel})."
                    return@launch
                }

                if (productDetailsCache[plan.productId] == null) {
                    queryProductDetailsInternal()
                }

                val details = productDetailsCache[plan.productId]
                if (details == null) {
                    _billingMessage.value =
                        "Subscription plan '${plan.productId}' is not yet active on Google Play Store for this build."
                    return@launch
                }

                val offerToken = details.subscriptionOfferDetails?.firstOrNull()?.offerToken
                val productParams = BillingFlowParams.ProductDetailsParams.newBuilder()
                    .setProductDetails(details)
                    .apply {
                        if (!offerToken.isNullOrBlank()) {
                            setOfferToken(offerToken)
                        }
                    }
                    .build()

                val flowParams = BillingFlowParams.newBuilder()
                    .setProductDetailsParamsList(listOf(productParams))
                    .build()

                val launchResult = billingClient.launchBillingFlow(activity, flowParams)
                if (launchResult.responseCode != BillingClient.BillingResponseCode.OK &&
                    launchResult.responseCode != BillingClient.BillingResponseCode.USER_CANCELED
                ) {
                    _billingMessage.value = launchResult.debugMessage.ifBlank {
                        "Could not open Google Play checkout."
                    }
                }
            } finally {
                _isProcessingPurchase.value = false
            }
        }
    }

    override fun onPurchasesUpdated(billingResult: BillingResult, purchases: List<Purchase>?) {
        when (billingResult.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                val list = purchases.orEmpty()
                scope.launch {
                    handlePurchasedList(list, notifySuccess = true)
                }
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> {
                _isProcessingPurchase.value = false
            }
            else -> {
                _isProcessingPurchase.value = false
                if (billingResult.debugMessage.isNotBlank()) {
                    _billingMessage.value = billingResult.debugMessage
                }
            }
        }
    }

    private suspend fun ensureConnected(): Boolean {
        if (billingClient.isReady) return true
        return suspendCancellableCoroutine { cont ->
            billingClient.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(result: BillingResult) {
                    if (cont.isActive) {
                        cont.resume(result.responseCode == BillingClient.BillingResponseCode.OK)
                    }
                }

                override fun onBillingServiceDisconnected() {
                    if (cont.isActive) {
                        cont.resume(false)
                    }
                }
            })
        }
    }

    private suspend fun queryProductDetailsInternal() {
        val products = SubscriptionPlan.entries.map { plan ->
            QueryProductDetailsParams.Product.newBuilder()
                .setProductId(plan.productId)
                .setProductType(BillingClient.ProductType.SUBS)
                .build()
        }
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(products)
            .build()

        val result = withContext(Dispatchers.IO) {
            billingClient.queryProductDetails(params)
        }
        if (result.billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
            val updatedPrices = _formattedPrices.value.toMutableMap()
            result.productDetailsList.orEmpty().forEach { details ->
                productDetailsCache[details.productId] = details
                val plan = SubscriptionPlan.fromProductId(details.productId) ?: return@forEach
                val phasePrice = details.subscriptionOfferDetails
                    ?.firstOrNull()
                    ?.pricingPhases
                    ?.pricingPhaseList
                    ?.firstOrNull()
                    ?.formattedPrice
                if (!phasePrice.isNullOrBlank()) {
                    updatedPrices[plan] = phasePrice
                }
            }
            _formattedPrices.value = updatedPrices
        }
    }

    private suspend fun syncActiveSubscriptionsInternal(notifyWhenEmpty: Boolean) {
        val params = QueryPurchasesParams.newBuilder()
            .setProductType(BillingClient.ProductType.SUBS)
            .build()
        val result = withContext(Dispatchers.IO) {
            billingClient.queryPurchasesAsync(params)
        }
        if (result.billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
            val foundActive = handlePurchasedList(result.purchasesList, notifySuccess = notifyWhenEmpty)
            if (notifyWhenEmpty && !foundActive) {
                _billingMessage.value = "No active OccluDeck Pro subscription found on Google Play."
            }
        } else if (notifyWhenEmpty) {
            _billingMessage.value = "Could not query Google Play subscriptions right now."
        }
    }

    private suspend fun handlePurchasedList(purchases: List<Purchase>, notifySuccess: Boolean): Boolean {
        val validPurchase = purchases.firstOrNull { purchase ->
            purchase.purchaseState == Purchase.PurchaseState.PURCHASED &&
                purchase.products.any { SubscriptionPlan.fromProductId(it) != null }
        }

        if (validPurchase == null) {
            entitlementRepository.updatePlaySubscriptionProduct(null)
            return false
        }

        if (!validPurchase.isAcknowledged) {
            val ackParams = AcknowledgePurchaseParams.newBuilder()
                .setPurchaseToken(validPurchase.purchaseToken)
                .build()
            withContext(Dispatchers.IO) {
                billingClient.acknowledgePurchase(ackParams)
            }
        }

        val matchedProductId = validPurchase.products.firstOrNull {
            SubscriptionPlan.fromProductId(it) != null
        }
        entitlementRepository.updatePlaySubscriptionProduct(matchedProductId)
        if (notifySuccess && matchedProductId != null) {
            val plan = SubscriptionPlan.fromProductId(matchedProductId)
            _billingMessage.value = "${plan?.title ?: "OccluDeck Pro"} unlocked!"
        }
        return matchedProductId != null
    }
}
