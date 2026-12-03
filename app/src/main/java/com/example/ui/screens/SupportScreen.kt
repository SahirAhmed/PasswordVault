package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.CheckCircleOutline
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.remote.SupportInquiryPayload
import com.example.model.SupportRequestDocument
import com.example.ui.components.MonochromeTag
import com.example.ui.components.VaultSectionHeader
import com.example.viewmodel.SupportSubmissionState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val SUPPORT_CATEGORIES = listOf(
    "Bug Report",
    "Sync & Local Vault",
    "Autofill",
    "AI Smart Import",
    "Security",
    "Feature Request",
    "Other",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SupportScreen(
    accountEmail: String?,
    submissionState: SupportSubmissionState,
    history: List<SupportRequestDocument>,
    onSubmitSupport: (SupportInquiryPayload) -> Unit,
    onResetSubmission: () -> Unit,
) {
    var selectedCategory by remember { mutableStateOf(SUPPORT_CATEGORIES.first()) }
    var subject by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var contactName by remember { mutableStateOf("") }
    var contactEmail by remember { mutableStateOf("") }
    var includeDeviceInfo by remember { mutableStateOf(true) }

    val isSending = submissionState is SupportSubmissionState.Sending
    val dateFormatter = remember { SimpleDateFormat("MMM dd, yyyy · HH:mm", Locale.getDefault()) }

    LaunchedEffect(submissionState) {
        if (submissionState is SupportSubmissionState.Sent) {
            subject = ""
            message = ""
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 720.dp)
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        VaultSectionHeader(
            eyebrow = "DIRECT HELP DESK",
            title = "Support",
        )

        Text(
            text = "Send a message directly to the Password Vault developer team. Your message is sent in-app without exposing recipient details.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (submissionState is SupportSubmissionState.Sent) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("support_sent_banner"),
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircleOutline,
                            contentDescription = "Support message sent",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp),
                        )
                        Text(
                            text = "MESSAGE DELIVERED",
                            style = MaterialTheme.typography.titleSmall,
                        )
                    }
                    Text(
                        text = submissionState.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = onResetSubmission,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("support_new_message_button"),
                    ) {
                        Text("SEND ANOTHER MESSAGE", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }

        if (submissionState is SupportSubmissionState.Error) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("support_error_banner"),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.ErrorOutline,
                        contentDescription = "Delivery issue",
                        modifier = Modifier
                            .padding(top = 2.dp)
                            .size(18.dp),
                    )
                    Text(
                        text = submissionState.message,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }

        // Support Message Form Card
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "TOPIC",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    SUPPORT_CATEGORIES.forEach { category ->
                        val selected = selectedCategory == category
                        FilterChip(
                            selected = selected,
                            onClick = { selectedCategory = category },
                            label = {
                                Text(
                                    text = category.uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                containerColor = MaterialTheme.colorScheme.surface,
                                labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = true,
                                selected = selected,
                                borderColor = MaterialTheme.colorScheme.outlineVariant,
                                selectedBorderColor = MaterialTheme.colorScheme.primary,
                            ),
                            modifier = Modifier.testTag("support_cat_${category.lowercase().replace(" ", "_")}"),
                        )
                    }
                }

                OutlinedTextField(
                    value = subject,
                    onValueChange = {
                        subject = it
                        if (submissionState is SupportSubmissionState.Error) onResetSubmission()
                    },
                    label = { Text("Subject *") },
                    placeholder = { Text("Short summary of your issue or feedback") },
                    singleLine = true,
                    enabled = !isSending,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("support_subject_input"),
                )

                OutlinedTextField(
                    value = message,
                    onValueChange = {
                        message = it
                        if (submissionState is SupportSubmissionState.Error) onResetSubmission()
                    },
                    label = { Text("Message *") },
                    placeholder = { Text("Describe what happened, steps to reproduce, or how we can help...") },
                    minLines = 4,
                    maxLines = 8,
                    enabled = !isSending,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("support_message_input"),
                )
            }
        }

        // Optional Contact Info Card
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "YOUR CONTACT INFO (OPTIONAL)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    MonochromeTag(text = "OPTIONAL")
                }

                Text(
                    text = "Leave blank to submit anonymously, or add your contact details if you would like a reply.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                OutlinedTextField(
                    value = contactName,
                    onValueChange = { contactName = it },
                    label = { Text("Your Name (optional)") },
                    singleLine = true,
                    enabled = !isSending,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("support_contact_name_input"),
                )

                OutlinedTextField(
                    value = contactEmail,
                    onValueChange = { contactEmail = it },
                    label = { Text("Reply Email (optional)") },
                    placeholder = { Text("name@example.com") },
                    singleLine = true,
                    enabled = !isSending,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("support_contact_email_input"),
                )

                if (!accountEmail.isNullOrBlank() && accountEmail.contains("@") && contactEmail != accountEmail) {
                    TextButton(
                        onClick = { contactEmail = accountEmail },
                        modifier = Modifier.testTag("support_fill_account_email_button"),
                    ) {
                        Text(
                            text = "USE SIGNED-IN EMAIL ($accountEmail)",
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Include App & Device Info",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = "Sends app name, version, and Android model to help diagnose issues.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = includeDeviceInfo,
                        onCheckedChange = { includeDeviceInfo = it },
                        enabled = !isSending,
                        modifier = Modifier.testTag("support_device_info_switch"),
                    )
                }
            }
        }

        // Zero-Knowledge Privacy Notice
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surface,
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Shield,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(18.dp),
                )
                Text(
                    text = "Your vault passwords, notes, and AES encryption keys are never included. Only Password Vault app metadata, your message, and any contact details you enter are transmitted.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Button(
            onClick = {
                onSubmitSupport(
                    SupportInquiryPayload(
                        category = selectedCategory,
                        subject = subject,
                        message = message,
                        contactName = contactName,
                        contactEmail = contactEmail,
                        includeDeviceInfo = includeDeviceInfo,
                    ),
                )
            },
            enabled = !isSending && subject.trim().length >= 2 && message.trim().length >= 5,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .testTag("support_send_button"),
        ) {
            if (isSending) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
                Spacer(Modifier.width(10.dp))
                Text("SENDING...", style = MaterialTheme.typography.labelLarge)
            } else {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Send,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text("SEND SUPPORT MESSAGE", style = MaterialTheme.typography.labelLarge)
            }
        }

        if (history.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = "RECENT SUPPORT REQUESTS",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                history.forEach { item ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("support_history_${item.id}"),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                MonochromeTag(text = item.category)
                                MonochromeTag(text = item.status, inverted = item.status == "SENT")
                            }
                            Text(
                                text = item.subject,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = item.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val timestampMs = item.createdAt?.toDate()?.time
                            if (timestampMs != null) {
                                Text(
                                    text = dateFormatter.format(Date(timestampMs)).uppercase(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(90.dp))
    }
}
