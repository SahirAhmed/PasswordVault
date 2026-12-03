package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.ai.AiClarifyingQuestion
import com.example.ai.ConflictAction
import com.example.ai.ImportedCredentialDraft
import com.example.ai.SmartImportEngine
import com.example.ai.UploadedAttachment
import com.example.ui.components.MonochromeTag
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.viewmodel.SmartImportUiState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SmartImportScreen(
    state: SmartImportUiState,
    onBack: () -> Unit,
    onAnalyze: (rawText: String, attachments: List<UploadedAttachment>) -> Unit,
    onAnswerQuestion: (questionId: String, answer: String) -> Unit,
    onSubmitAnswers: () -> Unit,
    onUpdateDraft: (ImportedCredentialDraft) -> Unit,
    onSetConflictAction: (tempId: String, action: ConflictAction) -> Unit,
    onRemoveDraft: (tempId: String) -> Unit,
    onCommitDrafts: () -> Unit,
    onReset: () -> Unit,
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    var rawText by remember { mutableStateOf("") }
    var attachments by remember { mutableStateOf<List<UploadedAttachment>>(emptyList()) }
    var showPrivacyConfirm by remember { mutableStateOf(false) }

    // Zero-permission Android Photo Picker for screenshots/photos
    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 6),
    ) { uris ->
        if (uris.isNotEmpty()) {
            val added = uris.map { uri ->
                val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
                UploadedAttachment(
                    uri = uri,
                    displayName = SmartImportEngine.resolveDisplayName(context, uri),
                    mimeType = mime,
                    isImage = true,
                )
            }
            attachments = attachments + added
        }
    }

    // Zero-permission Storage Access Framework picker for ANY file (TXT, CSV, PDF, JSON, MD, images...)
    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) {
            val added = uris.map { uri ->
                val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
                UploadedAttachment(
                    uri = uri,
                    displayName = SmartImportEngine.resolveDisplayName(context, uri),
                    mimeType = mime,
                    isImage = mime.startsWith("image/"),
                )
            }
            attachments = attachments + added
        }
    }

    if (showPrivacyConfirm) {
        AlertDialog(
            onDismissRequest = { showPrivacyConfirm = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text("AI Organization Notice", style = MaterialTheme.typography.titleLarge) },
            text = {
                Text(
                    "Your pasted text and selected uploads will be sent securely to Gemini AI solely to parse accounts, assign categories, and flag conflicts. Your existing vault passwords are NEVER sent. All approved entries are immediately encrypted with AES-256-GCM on this device.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showPrivacyConfirm = false
                        onAnalyze(rawText, attachments)
                    },
                    modifier = Modifier.testTag("smart_import_confirm_privacy_button"),
                ) {
                    Text("PROCEED WITH AI")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPrivacyConfirm = false }) {
                    Text("CANCEL")
                }
            },
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("smart_import_back_button"),
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
                Column {
                    Text("AI SMART IMPORT", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = "TEXT · SCREENSHOTS · ANY FILE · CONFLICT Q&A",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (state is SmartImportUiState.Review) {
                TextButton(onClick = onReset) {
                    Text("RESTART", style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        when (state) {
            is SmartImportUiState.Input -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(20.dp),
                ) {
                    Text(
                        text = "Drop in messy notes, screenshots of sticky notes, CSVs, PDFs, or text files. AI will separate every login, organize categories, check for conflicts, and ask clarifying questions if anything is ambiguous.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    Spacer(Modifier.height(16.dp))

                    OutlinedTextField(
                        value = rawText,
                        onValueChange = { rawText = it },
                        label = { Text("Paste unformatted credentials or notes") },
                        placeholder = {
                            Text(
                                "e.g.\nnetflix: alex@mail.com / Winter99!\nchase bank login alex_b pass #4421pin\nwork github alex@corp.io token...",
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            )
                        },
                        minLines = 7,
                        maxLines = 12,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("smart_import_raw_text_input"),
                    )

                    Spacer(Modifier.height(14.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = {
                                photoPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                )
                            },
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("smart_import_pick_photos_button"),
                        ) {
                            Icon(Icons.Default.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("SCREENSHOTS", style = MaterialTheme.typography.labelMedium)
                        }
                        OutlinedButton(
                            onClick = { filePicker.launch(arrayOf("*/*")) },
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("smart_import_pick_files_button"),
                        ) {
                            Icon(Icons.Default.AttachFile, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("UPLOAD FILE", style = MaterialTheme.typography.labelMedium)
                        }
                    }

                    if (attachments.isNotEmpty()) {
                        Spacer(Modifier.height(14.dp))
                        Text(
                            text = "ATTACHED FILES (${attachments.size})",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(8.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            attachments.forEach { att ->
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    shape = MaterialTheme.shapes.small,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        if (att.isImage) {
                                            AsyncImage(
                                                model = att.uri,
                                                contentDescription = att.displayName,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier
                                                    .size(40.dp)
                                                    .clip(RoundedCornerShape(6.dp)),
                                            )
                                        } else {
                                            Icon(
                                                Icons.Default.Description,
                                                contentDescription = null,
                                                modifier = Modifier.size(28.dp),
                                            )
                                        }
                                        Spacer(Modifier.width(10.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(att.displayName, style = MaterialTheme.typography.titleSmall, maxLines = 1)
                                            Text(
                                                att.mimeType,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                        IconButton(onClick = {
                                            attachments = attachments.filterNot { it.id == att.id }
                                        }) {
                                            Icon(Icons.Default.Close, contentDescription = "Remove attachment")
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(22.dp))

                    Button(
                        onClick = { showPrivacyConfirm = true },
                        enabled = rawText.isNotBlank() || attachments.isNotEmpty(),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("smart_import_analyze_button"),
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("ANALYZE & ORGANIZE WITH AI", style = MaterialTheme.typography.labelLarge)
                    }
                }
            }

            is SmartImportUiState.Analyzing -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(32.dp),
                    ) {
                        CircularProgressIndicator(strokeWidth = 2.5.dp)
                        Spacer(Modifier.height(20.dp))
                        Text("PARSING & CATEGORIZING...", style = MaterialTheme.typography.titleLarge)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Separating accounts, creating categories, and checking for conflicts or ambiguities.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            is SmartImportUiState.Review -> {
                val activeCount = state.analysis.drafts.count { it.conflictAction != ConflictAction.SKIP }
                Box(modifier = Modifier.fillMaxSize()) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(
                            start = 20.dp,
                            end = 20.dp,
                            top = 16.dp,
                            bottom = 104.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        // Summary Banner
                        item {
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                shape = MaterialTheme.shapes.medium,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    Text("AI ANALYSIS SUMMARY", style = MaterialTheme.typography.labelSmall)
                                    Spacer(Modifier.height(6.dp))
                                    Text(state.analysis.summary, style = MaterialTheme.typography.bodyMedium)
                                    if (state.analysis.createdCategories.isNotEmpty()) {
                                        Spacer(Modifier.height(10.dp))
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            state.analysis.createdCategories.forEach { cat ->
                                                MonochromeTag(text = cat)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (!state.inlineError.isNullOrBlank()) {
                            item {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    shape = MaterialTheme.shapes.small,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = state.inlineError,
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.padding(12.dp),
                                    )
                                }
                            }
                        }

                        // Clarifying Questions from AI
                        if (state.analysis.questions.isNotEmpty()) {
                            item {
                                AiQuestionsCard(
                                    questions = state.analysis.questions,
                                    isRefining = state.isRefining,
                                    onAnswerChanged = onAnswerQuestion,
                                    onSubmitAnswers = onSubmitAnswers,
                                )
                            }
                        }

                        // Draft Entries Header
                        item {
                            Text(
                                text = "PARSED CREDENTIALS (${state.analysis.drafts.size})",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        if (state.analysis.drafts.isEmpty()) {
                            item {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    shape = MaterialTheme.shapes.medium,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = "No complete credentials extracted yet. Answer any AI questions above or go back to provide additional notes.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(16.dp),
                                    )
                                }
                            }
                        }

                        items(state.analysis.drafts, key = { it.tempId }) { draft ->
                            DraftReviewCard(
                                draft = draft,
                                onUpdate = onUpdateDraft,
                                onConflictActionChange = { action -> onSetConflictAction(draft.tempId, action) },
                                onRemove = { onRemoveDraft(draft.tempId) },
                            )
                        }
                    }

                    // Sticky Bottom Encrypt & Save Bar
                    Surface(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth(),
                        color = MaterialTheme.colorScheme.background,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Button(
                            onClick = onCommitDrafts,
                            enabled = !state.isSaving && !state.isRefining && activeCount > 0,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp)
                                .height(52.dp)
                                .testTag("smart_import_save_all_button"),
                        ) {
                            if (state.isSaving) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                            } else {
                                Text(
                                    text = "ENCRYPT & SAVE $activeCount CREDENTIAL${if (activeCount == 1) "" else "S"}",
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                        }
                    }
                }
            }

            is SmartImportUiState.Completed -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(32.dp),
                    ) {
                        Icon(
                            Icons.Default.CheckCircle,
                            contentDescription = "Import complete",
                            modifier = Modifier.size(64.dp),
                        )
                        Spacer(Modifier.height(18.dp))
                        Text("VAULT UPDATED", style = MaterialTheme.typography.headlineMedium)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "${state.savedCount} added · ${state.updatedCount} updated · ${state.skippedCount} skipped",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(24.dp))
                        Button(
                            onClick = {
                                onReset()
                                onBack()
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("smart_import_done_button"),
                        ) {
                            Text("RETURN TO VAULT", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }

            is SmartImportUiState.Error -> {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(28.dp),
                    ) {
                        Icon(Icons.Default.WarningAmber, contentDescription = "Error", modifier = Modifier.size(48.dp))
                        Spacer(Modifier.height(14.dp))
                        Text("IMPORT ERROR", style = MaterialTheme.typography.titleLarge)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = state.message,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(20.dp))
                        Button(
                            onClick = onReset,
                            modifier = Modifier.testTag("smart_import_retry_button"),
                        ) {
                            Text("TRY AGAIN")
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiQuestionsCard(
    questions: List<AiClarifyingQuestion>,
    isRefining: Boolean,
    onAnswerChanged: (questionId: String, answer: String) -> Unit,
    onSubmitAnswers: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Default.HelpOutline, contentDescription = null, modifier = Modifier.size(20.dp))
                Text(
                    text = "AI NEEDS CLARIFICATION (${questions.size})",
                    style = MaterialTheme.typography.titleSmall,
                )
            }

            questions.forEach { q ->
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    MonochromeTag(text = q.reason, inverted = true)
                    Text(text = q.question, style = MaterialTheme.typography.bodyMedium)
                    if (q.suggestedAnswers.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            q.suggestedAnswers.forEach { chipText ->
                                val selected = q.userAnswer == chipText
                                FilterChip(
                                    selected = selected,
                                    onClick = { onAnswerChanged(q.id, chipText) },
                                    label = { Text(chipText, style = MaterialTheme.typography.bodySmall) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                    ),
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = q.userAnswer,
                        onValueChange = { onAnswerChanged(q.id, it) },
                        label = { Text("Your answer") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("ai_question_input_${q.id}"),
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }

            Button(
                onClick = onSubmitAnswers,
                enabled = !isRefining,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("ai_submit_answers_button"),
            ) {
                if (isRefining) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                } else {
                    Text("APPLY ANSWERS & RE-RESOLVE", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
private fun DraftReviewCard(
    draft: ImportedCredentialDraft,
    onUpdate: (ImportedCredentialDraft) -> Unit,
    onConflictActionChange: (ConflictAction) -> Unit,
    onRemove: () -> Unit,
) {
    var expandedEdit by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(
            width = if (draft.conflictDescription != null) 1.5.dp else 1.dp,
            color = if (draft.conflictDescription != null) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant
            },
        ),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MonochromeTag(text = draft.category)
                        MonochromeTag(text = draft.confidence)
                        if (draft.conflictDescription != null) {
                            MonochromeTag(text = "CONFLICT", inverted = true)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(text = draft.title, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = draft.username.ifBlank { "(No username)" },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row {
                    TextButton(onClick = { expandedEdit = !expandedEdit }) {
                        Text(if (expandedEdit) "DONE" else "EDIT", style = MaterialTheme.typography.labelSmall)
                    }
                    IconButton(onClick = onRemove) {
                        Icon(Icons.Default.DeleteOutline, contentDescription = "Remove draft")
                    }
                }
            }

            if (draft.ambiguityNote.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "NOTE: ${draft.ambiguityNote}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (draft.conflictDescription != null) {
                Spacer(Modifier.height(10.dp))
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = MaterialTheme.shapes.small,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(draft.conflictDescription, style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (draft.matchedExistingId != null) {
                                ConflictOptionChip(
                                    label = "UPDATE",
                                    selected = draft.conflictAction == ConflictAction.UPDATE_EXISTING,
                                    onClick = { onConflictActionChange(ConflictAction.UPDATE_EXISTING) },
                                )
                            }
                            ConflictOptionChip(
                                label = "KEEP BOTH",
                                selected = draft.conflictAction == ConflictAction.CREATE_NEW,
                                onClick = { onConflictActionChange(ConflictAction.CREATE_NEW) },
                            )
                            ConflictOptionChip(
                                label = "SKIP",
                                selected = draft.conflictAction == ConflictAction.SKIP,
                                onClick = { onConflictActionChange(ConflictAction.SKIP) },
                            )
                        }
                    }
                }
            }

            if (expandedEdit) {
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = draft.title,
                    onValueChange = { onUpdate(draft.copy(title = it)) },
                    label = { Text("Service Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = draft.username,
                    onValueChange = { onUpdate(draft.copy(username = it)) },
                    label = { Text("Username") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = draft.password,
                    onValueChange = { onUpdate(draft.copy(password = it)) },
                    label = { Text("Password") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = draft.category,
                    onValueChange = { onUpdate(draft.copy(category = it)) },
                    label = { Text("Category") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun ConflictOptionChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(6.dp),
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}
