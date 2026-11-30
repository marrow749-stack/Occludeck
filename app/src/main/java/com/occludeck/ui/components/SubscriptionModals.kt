package com.occludeck.ui.components

import android.accounts.AccountManager
import android.app.Activity
import android.app.KeyguardManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.occludeck.data.subscription.EntitlementRepository
import com.occludeck.domain.subscription.AssistantEntitlementEvaluator
import com.occludeck.domain.subscription.AssistantEntitlementState
import com.occludeck.domain.subscription.SubscriptionPlan
import com.occludeck.ui.theme.ClinicalOutline
import com.occludeck.ui.theme.ClinicalSurfaceVariant
import com.occludeck.ui.theme.MedicalBlue
import com.occludeck.ui.theme.MedicalTeal

@Composable
fun SubscriptionPaywallDialog(
    entitlement: AssistantEntitlementState,
    planPrices: Map<SubscriptionPlan, String>,
    isProcessing: Boolean,
    onSelectPlanAndSubscribe: (SubscriptionPlan) -> Unit,
    onRestorePurchases: () -> Unit,
    onOpenAdminVerification: () -> Unit,
    onDismiss: () -> Unit
) {
    var selectedPlan by remember { mutableStateOf(SubscriptionPlan.YEARLY) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (entitlement.isTrialExpired) Color(0xFFFEF3C7) else MedicalBlue.copy(alpha = 0.12f)
                ) {
                    Icon(
                        imageVector = if (entitlement.isTrialExpired) Icons.Rounded.Lock else Icons.Rounded.Star,
                        contentDescription = null,
                        tint = if (entitlement.isTrialExpired) Color(0xFFB45309) else MedicalBlue,
                        modifier = Modifier.padding(8.dp).size(20.dp)
                    )
                }
                Column {
                    Text(
                        text = "OccluDeck Pro",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    val subtitle = when {
                        entitlement.isAdminLifetime -> "Admin Lifetime Pro Active"
                        entitlement.isProActive -> "${entitlement.activePlan?.title ?: "Pro"} Active"
                        entitlement.isTrialExpired -> "3-day free trial ended"
                        entitlement.isTrialActive -> "Trial: ${entitlement.remainingTrialFormatted}"
                        else -> "Includes 3-day free trial"
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (entitlement.isTrialExpired) Color(0xFFB45309) else MedicalTeal
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = if (entitlement.isTrialExpired) {
                        "Your 3-day free trial for the Floating Assistant Ball has ended. Choose a Pro plan below to continue capturing and masking over PDFs."
                    } else {
                        "Unlock unlimited Floating Assistant Ball access over any PDF app with rapid capture, non-destructive crop, and direct AnkiDroid push."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    ProFeatureLine("Floating Assistant Ball over any PDF reader")
                    ProFeatureLine("Instant screenshot capture & Mini Occluder Tab")
                    ProFeatureLine("Unlimited multi-card AnkiDroid deck export")
                }

                PlanOptionCard(
                    plan = SubscriptionPlan.YEARLY,
                    displayPrice = planPrices[SubscriptionPlan.YEARLY] ?: SubscriptionPlan.YEARLY.defaultFormattedPrice,
                    selected = selectedPlan == SubscriptionPlan.YEARLY,
                    onClick = { selectedPlan = SubscriptionPlan.YEARLY }
                )

                PlanOptionCard(
                    plan = SubscriptionPlan.MONTHLY,
                    displayPrice = planPrices[SubscriptionPlan.MONTHLY] ?: SubscriptionPlan.MONTHLY.defaultFormattedPrice,
                    selected = selectedPlan == SubscriptionPlan.MONTHLY,
                    onClick = { selectedPlan = SubscriptionPlan.MONTHLY }
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = onRestorePurchases,
                        enabled = !isProcessing
                    ) {
                        Text("Restore Purchase")
                    }
                    TextButton(
                        onClick = onOpenAdminVerification,
                        enabled = !isProcessing
                    ) {
                        Text("Admin Access")
                    }
                }
            }
        },
        confirmButton = {
            val ctaPrice = planPrices[selectedPlan] ?: selectedPlan.defaultFormattedPrice
            Button(
                onClick = { onSelectPlanAndSubscribe(selectedPlan) },
                enabled = !isProcessing && !entitlement.isProActive,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MedicalBlue,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(10.dp)
            ) {
                if (isProcessing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = Color.White
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Connecting...")
                } else if (entitlement.isProActive) {
                    Text("Already Unlocked")
                } else {
                    Text("Subscribe $ctaPrice${selectedPlan.billingCycleLabel}")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}

@Composable
private fun ProFeatureLine(label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.CheckCircle,
            contentDescription = null,
            tint = MedicalTeal,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun PlanOptionCard(
    plan: SubscriptionPlan,
    displayPrice: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) MedicalBlue.copy(alpha = 0.08f) else ClinicalSurfaceVariant
        ),
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) MedicalBlue else ClinicalOutline
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = plan.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (plan.badge != null) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MedicalTeal
                        ) {
                            Text(
                                text = plan.badge,
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Text(
                    text = "$displayPrice${plan.billingCycleLabel}",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = MedicalBlue
                )
            }
            if (plan.savingsNote != null) {
                Text(
                    text = plan.savingsNote,
                    style = MaterialTheme.typography.labelMedium,
                    color = MedicalTeal
                )
            } else {
                Text(
                    text = "Cancel anytime from Google Play",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun AdminVerificationDialog(
    entitlement: AssistantEntitlementState,
    onAdminVerified: (accountName: String?, accountType: String?) -> Boolean,
    onRevokeAdmin: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var emailInput by remember { mutableStateOf("") }
    var localError by remember { mutableStateOf<String?>(null) }
    var pendingAccountName by remember { mutableStateOf<String?>(null) }
    var pendingAccountType by remember { mutableStateOf<String?>(null) }

    val deviceCredentialLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val verified = onAdminVerified(pendingAccountName, pendingAccountType)
            if (verified) {
                onDismiss()
            } else {
                localError = "Selected Google account does not match the authorized admin account."
            }
        } else {
            localError = "Device verification was canceled."
        }
        pendingAccountName = null
        pendingAccountType = null
    }

    val googleAccountPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode != Activity.RESULT_OK || result.data == null) {
            localError = "Google account selection was canceled."
            return@rememberLauncherForActivityResult
        }

        val chosenName = result.data?.getStringExtra(AccountManager.KEY_ACCOUNT_NAME)
        val chosenType = result.data?.getStringExtra(AccountManager.KEY_ACCOUNT_TYPE)
        if (chosenType != EntitlementRepository.GOOGLE_ACCOUNT_TYPE ||
            !AssistantEntitlementEvaluator.isAuthorizedAdminEmail(chosenName)
        ) {
            localError = "Selected account (${chosenName ?: "unknown"}) is not authorized for lifetime admin access."
            return@rememberLauncherForActivityResult
        }

        val keyguardManager = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        @Suppress("DEPRECATION")
        val confirmIntent = if (keyguardManager?.isDeviceSecure == true) {
            keyguardManager.createConfirmDeviceCredentialIntent(
                "Verify Admin Access",
                "Confirm your device lock to unlock lifetime admin Pro for ${AssistantEntitlementEvaluator.ADMIN_EMAIL}."
            )
        } else {
            null
        }

        if (confirmIntent != null) {
            pendingAccountName = chosenName
            pendingAccountType = chosenType
            runCatching {
                deviceCredentialLauncher.launch(confirmIntent)
            }.onFailure {
                val verified = onAdminVerified(chosenName, chosenType)
                if (verified) onDismiss() else localError = "Admin verification failed."
            }
        } else {
            val verified = onAdminVerified(chosenName, chosenType)
            if (verified) {
                onDismiss()
            } else {
                localError = "Admin verification failed."
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.VerifiedUser,
                    contentDescription = null,
                    tint = MedicalBlue
                )
                Text("Admin Verification")
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (entitlement.isAdminLifetime) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0xFFECFDF5),
                        border = BorderStroke(1.dp, MedicalTeal)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Admin Lifetime Access Active",
                                style = MaterialTheme.typography.titleMedium,
                                color = MedicalTeal
                            )
                            Text(
                                text = "Verified account: ${entitlement.verifiedAdminEmail ?: AssistantEntitlementEvaluator.ADMIN_EMAIL}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                } else {
                    Text(
                        text = "Enter the admin email (${AssistantEntitlementEvaluator.ADMIN_EMAIL}) and verify it against your signed-in Google account on this device for lifetime Pro access.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    OutlinedTextField(
                        value = emailInput,
                        onValueChange = {
                            emailInput = it
                            localError = null
                        },
                        label = { Text("Admin Email") },
                        placeholder = { Text(AssistantEntitlementEvaluator.ADMIN_EMAIL) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (localError != null) {
                        Text(
                            text = localError!!,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (entitlement.isAdminLifetime) {
                OutlinedButton(
                    onClick = {
                        onRevokeAdmin()
                        onDismiss()
                    }
                ) {
                    Text("Sign Out Admin")
                }
            } else {
                Button(
                    onClick = {
                        if (!AssistantEntitlementEvaluator.isAuthorizedAdminEmail(emailInput)) {
                            localError = "Only ${AssistantEntitlementEvaluator.ADMIN_EMAIL} is eligible for admin verification."
                            return@Button
                        }
                        @Suppress("DEPRECATION")
                        val pickerIntent = AccountManager.newChooseAccountIntent(
                            null,
                            null,
                            arrayOf(EntitlementRepository.GOOGLE_ACCOUNT_TYPE),
                            null,
                            null,
                            null,
                            null
                        )
                        runCatching {
                            googleAccountPickerLauncher.launch(pickerIntent)
                        }.onFailure {
                            localError = "Google account verification is unavailable on this device."
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MedicalBlue,
                        contentColor = Color.White
                    )
                ) {
                    Text("Verify Google Account")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}

@Composable
fun AboutAppDialog(
    entitlement: AssistantEntitlementState,
    onOpenSubscription: () -> Unit,
    onOpenAdminVerification: () -> Unit,
    onSupportFeedback: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val versionName = remember(context) {
        runCatching {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0.0"
        }.getOrDefault("1.0.0")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MedicalBlue.copy(alpha = 0.12f)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = null,
                        tint = MedicalBlue,
                        modifier = Modifier.padding(8.dp).size(20.dp)
                    )
                }
                Column {
                    Text(
                        text = "About OccluDeck",
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = "Version $versionName",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "OccluDeck is built for fast, occlusion-first medical and diagram flashcard creation. Mask key labels from gallery images or PDFs and export directly into AnkiDroid with optional Front, Extra, and Tags.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = ClinicalSurfaceVariant,
                    border = BorderStroke(1.dp, ClinicalOutline)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "Support & Feedback",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = AssistantEntitlementEvaluator.SUPPORT_EMAIL,
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MedicalBlue
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    launchSupportEmail(context, onSupportFeedback)
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MedicalBlue,
                                    contentColor = Color.White
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Email,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Email")
                            }
                            OutlinedButton(
                                onClick = {
                                    copySupportEmail(context, onSupportFeedback)
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ContentCopy,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Copy")
                            }
                        }
                    }
                }

                HorizontalDivider(color = ClinicalOutline)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Assistant Plan",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        val planSummary = when {
                            entitlement.isAdminLifetime -> "Admin Lifetime Pro"
                            entitlement.isProActive -> entitlement.activePlan?.title ?: "OccluDeck Pro"
                            entitlement.isTrialActive -> "Free Trial (${entitlement.remainingTrialFormatted})"
                            entitlement.isTrialNotStarted -> "3-Day Free Trial Ready"
                            else -> "Trial Ended (Locked)"
                        }
                        Text(
                            text = planSummary,
                            style = MaterialTheme.typography.titleMedium,
                            color = if (entitlement.isTrialExpired) Color(0xFFB45309) else MedicalTeal
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(
                            onClick = {
                                onDismiss()
                                onOpenAdminVerification()
                            }
                        ) {
                            Text("Admin")
                        }
                        TextButton(
                            onClick = {
                                onDismiss()
                                onOpenSubscription()
                            }
                        ) {
                            Text(if (entitlement.isProActive) "Plan" else "Upgrade")
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Done")
            }
        }
    )
}

fun launchSupportEmail(
    context: Context,
    onFeedback: (String) -> Unit
) {
    val intent = Intent(Intent.ACTION_SENDTO).apply {
        data = Uri.parse("mailto:${AssistantEntitlementEvaluator.SUPPORT_EMAIL}")
        putExtra(Intent.EXTRA_SUBJECT, "OccluDeck Support")
    }
    runCatching {
        context.startActivity(intent)
    }.onFailure {
        copySupportEmail(context, onFeedback)
    }
}

private fun copySupportEmail(
    context: Context,
    onFeedback: (String) -> Unit
) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    clipboard?.setPrimaryClip(
        ClipData.newPlainText("Support Email", AssistantEntitlementEvaluator.SUPPORT_EMAIL)
    )
    onFeedback("Copied ${AssistantEntitlementEvaluator.SUPPORT_EMAIL} to clipboard.")
}
