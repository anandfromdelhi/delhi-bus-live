package com.cityzip.live.ui.corridor

import android.util.Patterns
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.cityzip.live.R
import com.cityzip.live.model.AppFeedbackQuotaDto
import com.cityzip.live.model.AppFeedbackSubmitRequest
import com.cityzip.live.network.CityZipApiClient
import com.cityzip.live.telemetry.TelemetryManager
import kotlinx.coroutines.launch

private const val FEEDBACK_MAX_WORDS = 200

@Composable
fun AppFeedbackScreen(
    serverUrl: String,
    apiClient: CityZipApiClient,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val userId = remember { TelemetryManager.installIdOrNull() ?: "anonymous-device" }

    var message by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var email by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }

    var quota by remember { mutableStateOf(AppFeedbackQuotaDto()) }
    var isSubmitting by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var submittedOk by remember { mutableStateOf(false) }
    var showTncDialog by remember { mutableStateOf(false) }

    val wordCount = remember(message) {
        message.trim().split(Regex("\\s+")).count { it.isNotBlank() }
    }
    val emailTrim = email.trim()
    val phoneDigits = phone.filter { it.isDigit() }
    val hasValidEmail = emailTrim.isNotEmpty() && Patterns.EMAIL_ADDRESS.matcher(emailTrim).matches()
    val hasValidPhone = phoneDigits.length >= 10
    val hasValidContact = (emailTrim.isEmpty() || hasValidEmail) &&
        (phone.trim().isEmpty() || hasValidPhone) &&
        (hasValidEmail || hasValidPhone)
    val quotaBlocked = quota.dailyRemaining <= 0 || quota.monthlyRemaining <= 0

    val canSubmit = !isSubmitting &&
        !quotaBlocked &&
        wordCount in 1..FEEDBACK_MAX_WORDS &&
        name.trim().isNotEmpty() &&
        hasValidContact

    LaunchedEffect(serverUrl, userId) {
        runCatching { apiClient.getAppFeedbackQuota(serverUrl, userId) }
            .onSuccess { quota = it.quota }
    }

    if (showTncDialog) {
        AlertDialog(
            onDismissRequest = { showTncDialog = false },
            title = { Text("Terms & Conditions", fontWeight = FontWeight.ExtraBold) },
            text = {
                Text(
                    "• Submitting a suggestion, idea, or complaint does not guarantee any reward or compensation.\n" +
                        "• Any rewards, if offered, are solely at CityZip's discretion.\n" +
                        "• CityZip reserves the right to select recipients, modify, or discontinue rewards at any time without prior notice.\n" +
                        "• If selected, we will reach out using the email or phone number you provided.",
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            confirmButton = {
                TextButton(onClick = { showTncDialog = false }) {
                    Text("Close")
                }
            },
        )
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding(),
        topBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                    )
                }
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "Ideas & Complaints",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Lightbulb,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Column {
                        Text(
                            text = "Shape CityZip with your feedback",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "Remaining quota: ${quota.dailyRemaining}/${quota.dailyLimit} today · ${quota.monthlyRemaining}/${quota.monthlyLimit} this month",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (submittedOk) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = "Thank you! Your suggestion has been submitted.",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            OutlinedTextField(
                value = message,
                onValueChange = {
                    message = it
                    submittedOk = false
                    errorText = null
                },
                label = { Text("Suggestions or complaints (add, remove, or change)") },
                placeholder = { Text("Describe any feature you'd like to add, remove, or improve...") },
                minLines = 4,
                maxLines = 8,
                isError = wordCount > FEEDBACK_MAX_WORDS,
                supportingText = {
                    Text(
                        text = "$wordCount / $FEEDBACK_MAX_WORDS words",
                        color = if (wordCount > FEEDBACK_MAX_WORDS) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = name,
                onValueChange = {
                    name = it
                    errorText = null
                },
                label = { Text("Name *") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            Text(
                text = "Contact (fill at least one: Email or Phone Number)",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            OutlinedTextField(
                value = email,
                onValueChange = {
                    email = it
                    errorText = null
                },
                label = { Text("Email") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                isError = emailTrim.isNotEmpty() && !hasValidEmail,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = phone,
                onValueChange = {
                    phone = it
                    errorText = null
                },
                label = { Text("Phone Number") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                isError = phone.trim().isNotEmpty() && !hasValidPhone,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            errorText?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            if (quotaBlocked) {
                Text(
                    text = if (quota.dailyRemaining <= 0) {
                        "You've reached the limit of ${quota.dailyLimit} submissions today."
                    } else {
                        "You've reached the limit of ${quota.monthlyLimit} submissions this month."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Button(
                onClick = {
                    isSubmitting = true
                    errorText = null
                    scope.launch {
                        runCatching {
                            apiClient.submitAppFeedback(
                                serverUrl,
                                AppFeedbackSubmitRequest(
                                    userId = userId,
                                    name = name.trim(),
                                    email = emailTrim,
                                    phone = phone.trim(),
                                    message = message.trim(),
                                ),
                            )
                        }.onSuccess { resp ->
                            isSubmitting = false
                            quota = resp.quota
                            submittedOk = true
                            message = ""
                        }.onFailure { exc ->
                            isSubmitting = false
                            errorText = exc.message ?: "Failed to submit. Please try again."
                        }
                    }
                },
                enabled = canSubmit,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
            ) {
                if (isSubmitting) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    Text("Submit", fontWeight = FontWeight.Bold)
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "If we like your suggestion you might get Rewarded, ",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "TnC apply",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    textDecoration = TextDecoration.Underline,
                    modifier = Modifier.clickable { showTncDialog = true },
                )
            }

            Spacer(Modifier.height(12.dp))
        }
    }
}
