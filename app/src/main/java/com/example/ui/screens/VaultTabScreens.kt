package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Casino
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.VaultCategories
import com.example.model.VaultCredential
import com.example.security.PasswordGenOptions
import com.example.security.PasswordGenerator
import com.example.security.PasswordStrength
import com.example.ui.components.MonochromeTag
import com.example.ui.components.StrengthMeterBar
import com.example.ui.components.VaultArchitecturalEmblem
import com.example.ui.components.VaultMonogramBadge
import com.example.ui.components.VaultSectionHeader
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.viewmodel.SyncBannerState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

@Composable
fun VaultHomeScreen(
    credentials: List<VaultCredential>,
    syncState: SyncBannerState,
    onCredentialClick: (VaultCredential) -> Unit,
    onQuickCopyPassword: (VaultCredential) -> Unit,
    onAddManualClick: () -> Unit,
    onOpenAiImport: () -> Unit,
    onLockVault: () -> Unit,
    onSyncNow: () -> Unit,
) {
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("All") }

    val availableCategories by remember(credentials) {
        derivedStateOf {
            val dynamic = credentials.map { it.category }.filter { it.isNotBlank() }.distinct().sorted()
            val list = mutableListOf("All")
            if (credentials.any { it.favorite }) list.add("Favorites")
            list.addAll(dynamic)
            list
        }
    }

    val filteredCredentials by remember(credentials, searchQuery, selectedCategory) {
        derivedStateOf {
            credentials.filter { item ->
                val matchesCat = when (selectedCategory) {
                    "All" -> true
                    "Favorites" -> item.favorite
                    else -> item.category.equals(selectedCategory, ignoreCase = true)
                }
                val q = searchQuery.trim()
                val matchesQuery = q.isEmpty() ||
                    item.title.contains(q, ignoreCase = true) ||
                    item.username.contains(q, ignoreCase = true) ||
                    item.url.contains(q, ignoreCase = true) ||
                    item.category.contains(q, ignoreCase = true)
                matchesCat && matchesQuery
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 720.dp),
    ) {
        // Minimalist Architectural Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            VaultSectionHeader(
                eyebrow = "${credentials.size} ENCRYPTED ENTRIES",
                title = "Password Vault",
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Surface(
                    modifier = Modifier
                        .clickable { onSyncNow() }
                        .testTag("vault_sync_chip"),
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        val icon = when (syncState) {
                            SyncBannerState.LocalOnly -> Icons.Default.Smartphone
                            is SyncBannerState.Error -> Icons.Default.CloudOff
                            else -> Icons.Default.CloudDone
                        }
                        Icon(icon, contentDescription = "Vault storage status", modifier = Modifier.size(14.dp))
                        Text(
                            text = when (syncState) {
                                SyncBannerState.LocalOnly -> "LOCAL"
                                SyncBannerState.Syncing -> "SYNCING"
                                is SyncBannerState.Synced -> "E2EE"
                                is SyncBannerState.Error -> "OFFLINE"
                                SyncBannerState.Idle -> "VAULT"
                            },
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
                IconButton(
                    onClick = onLockVault,
                    modifier = Modifier.testTag("vault_lock_now_button"),
                ) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = "Lock vault immediately",
                    )
                }
            }
        }

        // Quick Action Bar: AI Smart Import + Manual Add
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Button(
                onClick = onOpenAiImport,
                modifier = Modifier
                    .weight(1.3f)
                    .height(48.dp)
                    .testTag("vault_ai_import_button"),
            ) {
                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(8.dp))
                Text("AI SMART IMPORT", style = MaterialTheme.typography.labelLarge)
            }
            OutlinedButton(
                onClick = onAddManualClick,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("vault_add_manual_button"),
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text("NEW ENTRY", style = MaterialTheme.typography.labelLarge)
            }
        }

        Spacer(Modifier.height(14.dp))

        // Search Bar
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Search accounts, emails, domains...") },
            singleLine = true,
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { searchQuery = "" }) {
                        Icon(Icons.Default.Close, contentDescription = "Clear search")
                    }
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .testTag("vault_search_input"),
        )

        Spacer(Modifier.height(10.dp))

        // Category Filter Row
        if (availableCategories.size > 1) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(availableCategories) { category ->
                    val selected = selectedCategory == category
                    FilterChip(
                        selected = selected,
                        onClick = { selectedCategory = category },
                        label = { Text(category.uppercase(), style = MaterialTheme.typography.labelSmall) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                            containerColor = MaterialTheme.colorScheme.surfaceContainer,
                            labelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = selected,
                            borderColor = MaterialTheme.colorScheme.outlineVariant,
                            selectedBorderColor = MaterialTheme.colorScheme.primary,
                        ),
                        modifier = Modifier.testTag("category_chip_${category.lowercase()}"),
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        if (credentials.isEmpty()) {
            VaultEmptyState(
                onOpenAiImport = onOpenAiImport,
                onAddManualClick = onAddManualClick,
            )
        } else if (filteredCredentials.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "No credentials match \"$searchQuery\" in $selectedCategory.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(filteredCredentials, key = { it.id }) { item ->
                    CredentialListCard(
                        credential = item,
                        onClick = { onCredentialClick(item) },
                        onQuickCopy = { onQuickCopyPassword(item) },
                    )
                }
            }
        }
    }
}

@Composable
private fun CredentialListCard(
    credential: VaultCredential,
    onClick: () -> Unit,
    onQuickCopy: () -> Unit,
) {
    val strength = remember(credential.password) { PasswordGenerator.evaluateStrength(credential.password) }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("credential_card_${credential.id}"),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            VaultMonogramBadge(
                title = credential.title,
                inverted = credential.favorite,
            )
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = credential.title,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (credential.favorite) {
                        Icon(
                            imageVector = Icons.Default.Star,
                            contentDescription = "Favorite",
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = credential.username.ifBlank { credential.url.ifBlank { "No username" } },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MonochromeTag(text = credential.category)
                    if (strength == PasswordStrength.WEAK) {
                        MonochromeTag(text = "WEAK", inverted = true)
                    }
                }
            }
            IconButton(
                onClick = onQuickCopy,
                modifier = Modifier.testTag("quick_copy_${credential.id}"),
            ) {
                Icon(
                    imageVector = Icons.Default.ContentCopy,
                    contentDescription = "Copy password for ${credential.title}",
                )
            }
        }
    }
}

@Composable
private fun VaultEmptyState(
    onOpenAiImport: () -> Unit,
    onAddManualClick: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(28.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        VaultArchitecturalEmblem(size = 76.dp)
        Spacer(Modifier.height(20.dp))
        Text(
            text = "YOUR VAULT IS READY",
            style = MaterialTheme.typography.headlineMedium,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Paste messy account notes, upload screenshots or text files into AI Smart Import, or add your first login manually.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(22.dp))
        Button(
            onClick = onOpenAiImport,
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .testTag("empty_ai_import_button"),
        ) {
            Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("IMPORT SCATTERED NOTES WITH AI", style = MaterialTheme.typography.labelLarge)
        }
        Spacer(Modifier.height(10.dp))
        OutlinedButton(
            onClick = onAddManualClick,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("empty_add_manual_button"),
        ) {
            Text("CREATE FIRST CREDENTIAL", style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
fun CredentialDetailScreen(
    credential: VaultCredential,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onToggleFavorite: () -> Unit,
    onCopyField: (label: String, value: String) -> Unit,
) {
    BackHandler(onBack = onBack)

    var revealPassword by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    val strength = remember(credential.password) { PasswordGenerator.evaluateStrength(credential.password) }
    val entropy = remember(credential.password) { PasswordGenerator.estimateEntropyBits(credential.password) }
    val dateFormatter = remember { SimpleDateFormat("MMM dd, yyyy · HH:mm", Locale.getDefault()) }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            title = { Text("Delete Credential?", style = MaterialTheme.typography.titleLarge) },
            text = {
                Text(
                    "\"${credential.title}\" will be permanently removed from your vault.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        onDelete()
                    },
                    modifier = Modifier.testTag("confirm_delete_button"),
                ) {
                    Text("DELETE")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("CANCEL")
                }
            },
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("detail_back_button"),
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to vault")
            }
            Row {
                IconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier.testTag("detail_favorite_button"),
                ) {
                    Icon(
                        imageVector = if (credential.favorite) Icons.Default.Star else Icons.Default.StarBorder,
                        contentDescription = "Toggle favorite",
                    )
                }
                IconButton(
                    onClick = onEdit,
                    modifier = Modifier.testTag("detail_edit_button"),
                ) {
                    Icon(Icons.Default.Edit, contentDescription = "Edit credential")
                }
                IconButton(
                    onClick = { showDeleteConfirm = true },
                    modifier = Modifier.testTag("detail_delete_button"),
                ) {
                    Icon(Icons.Default.DeleteOutline, contentDescription = "Delete credential")
                }
            }
        }

        Spacer(Modifier.height(10.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            VaultMonogramBadge(title = credential.title, size = 56.dp, inverted = true)
            Column {
                Text(text = credential.title, style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(4.dp))
                MonochromeTag(text = credential.category)
            }
        }

        Spacer(Modifier.height(24.dp))

        // Username Block
        DetailCopyCard(
            label = "USERNAME / EMAIL",
            value = credential.username.ifBlank { "—" },
            canCopy = credential.username.isNotBlank(),
            onCopy = { onCopyField("Username", credential.username) },
            testTag = "detail_copy_username",
        )

        Spacer(Modifier.height(12.dp))

        // Password Block
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "PASSWORD",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row {
                        IconButton(
                            onClick = { revealPassword = !revealPassword },
                            modifier = Modifier.testTag("detail_toggle_password"),
                        ) {
                            Icon(
                                imageVector = if (revealPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = "Reveal or hide password",
                            )
                        }
                        IconButton(
                            onClick = { onCopyField("Password", credential.password) },
                            modifier = Modifier.testTag("detail_copy_password"),
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = "Copy password")
                        }
                    }
                }
                AnimatedContent(targetState = revealPassword, label = "passwordReveal") { shown ->
                    Text(
                        text = if (shown) {
                            credential.password.ifBlank { "—" }
                        } else {
                            "•".repeat(credential.password.length.coerceIn(8, 24))
                        },
                        style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                    )
                }
                if (credential.password.isNotBlank()) {
                    Spacer(Modifier.height(14.dp))
                    StrengthMeterBar(strength = strength, entropyBits = entropy)
                }
            }
        }

        if (credential.url.isNotBlank()) {
            Spacer(Modifier.height(12.dp))
            DetailCopyCard(
                label = "WEBSITE / DOMAIN",
                value = credential.url,
                canCopy = true,
                onCopy = { onCopyField("Website URL", credential.url) },
                testTag = "detail_copy_url",
            )
        }

        if (credential.packageName.isNotBlank()) {
            Spacer(Modifier.height(12.dp))
            DetailCopyCard(
                label = "ANDROID APP PACKAGE (AUTOFILL)",
                value = credential.packageName,
                canCopy = true,
                onCopy = { onCopyField("Package Name", credential.packageName) },
                testTag = "detail_copy_pkg",
            )
        }

        if (credential.notes.isNotBlank()) {
            Spacer(Modifier.height(12.dp))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = MaterialTheme.shapes.medium,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "ENCRYPTED NOTES",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(text = credential.notes, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        Spacer(Modifier.height(20.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(Modifier.height(12.dp))
        Text(
            text = "AES-256-GCM ENCRYPTED · UPDATED ${dateFormatter.format(Date(credential.updatedAtMs)).uppercase()}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(80.dp))
    }
}

@Composable
private fun DetailCopyCard(
    label: String,
    value: String,
    canCopy: Boolean,
    onCopy: () -> Unit,
    testTag: String,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = value,
                    style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                )
            }
            if (canCopy) {
                IconButton(onClick = onCopy, modifier = Modifier.testTag(testTag)) {
                    Icon(Icons.Default.ContentCopy, contentDescription = "Copy $label")
                }
            }
        }
    }
}

@Composable
fun CredentialEditorScreen(
    existing: VaultCredential?,
    prefilledPassword: String? = null,
    existingCategories: List<String>,
    onBack: () -> Unit,
    onSave: (VaultCredential) -> Unit,
) {
    BackHandler(onBack = onBack)

    var title by remember(existing) { mutableStateOf(existing?.title.orEmpty()) }
    var username by remember(existing) { mutableStateOf(existing?.username.orEmpty()) }
    var password by remember(existing, prefilledPassword) {
        mutableStateOf(prefilledPassword ?: existing?.password.orEmpty())
    }
    var url by remember(existing) { mutableStateOf(existing?.url.orEmpty()) }
    var packageName by remember(existing) { mutableStateOf(existing?.packageName.orEmpty()) }
    var category by remember(existing) { mutableStateOf(existing?.category ?: "General") }
    var notes by remember(existing) { mutableStateOf(existing?.notes.orEmpty()) }
    var revealPassword by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val categoryOptions = remember(existingCategories) {
        (VaultCategories.PRESET + existingCategories).distinct()
    }
    val strength = remember(password) { PasswordGenerator.evaluateStrength(password) }
    val entropy = remember(password) { PasswordGenerator.estimateEntropyBits(password) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("editor_back_button"),
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Cancel editing")
                }
                Text(
                    text = if (existing == null) "NEW CREDENTIAL" else "EDIT CREDENTIAL",
                    style = MaterialTheme.typography.titleLarge,
                )
            }
            Button(
                onClick = {
                    if (title.isBlank()) {
                        errorMessage = "Enter a service or account title."
                        return@Button
                    }
                    val now = System.currentTimeMillis()
                    val passwordChanged = existing == null || existing.password != password
                    val result = VaultCredential(
                        id = existing?.id ?: UUID.randomUUID().toString(),
                        title = title.trim(),
                        username = username.trim(),
                        password = password,
                        url = url.trim(),
                        packageName = packageName.trim(),
                        category = category.trim().ifBlank { "General" },
                        notes = notes.trim(),
                        favorite = existing?.favorite ?: false,
                        passwordUpdatedAtMs = if (passwordChanged) now else existing.passwordUpdatedAtMs,
                        updatedAtMs = now,
                    )
                    onSave(result)
                },
                modifier = Modifier.testTag("editor_save_button"),
            ) {
                Text("SAVE", style = MaterialTheme.typography.labelLarge)
            }
        }

        Spacer(Modifier.height(14.dp))

        if (errorMessage != null) {
            Text(
                text = errorMessage.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.height(8.dp))
        }

        OutlinedTextField(
            value = title,
            onValueChange = {
                title = it
                errorMessage = null
            },
            label = { Text("Service / Account Name *") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("editor_title_input"),
        )

        Spacer(Modifier.height(12.dp))

        OutlinedTextField(
            value = username,
            onValueChange = { username = it },
            label = { Text("Username or Email") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("editor_username_input"),
        )

        Spacer(Modifier.height(12.dp))

        OutlinedTextField(
            value = password,
            onValueChange = { password = it },
            label = { Text("Password") },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = JetBrainsMonoFontFamily),
            trailingIcon = {
                Row {
                    IconButton(
                        onClick = {
                            password = PasswordGenerator.generatePassword(PasswordGenOptions(length = 20))
                            revealPassword = true
                        },
                        modifier = Modifier.testTag("editor_generate_password_button"),
                    ) {
                        Icon(Icons.Default.Casino, contentDescription = "Generate strong password")
                    }
                    IconButton(onClick = { revealPassword = !revealPassword }) {
                        Icon(
                            imageVector = if (revealPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = "Toggle password visibility",
                        )
                    }
                }
            },
            visualTransformation = if (revealPassword) {
                androidx.compose.ui.text.input.VisualTransformation.None
            } else {
                androidx.compose.ui.text.input.PasswordVisualTransformation()
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("editor_password_input"),
        )

        if (password.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            StrengthMeterBar(strength = strength, entropyBits = entropy)
        }

        Spacer(Modifier.height(14.dp))

        Text(
            text = "CATEGORY",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(categoryOptions) { cat ->
                val selected = category.equals(cat, ignoreCase = true)
                FilterChip(
                    selected = selected,
                    onClick = { category = cat },
                    label = { Text(cat.uppercase(), style = MaterialTheme.typography.labelSmall) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = category,
            onValueChange = { category = it },
            label = { Text("Or enter custom category") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("editor_category_input"),
        )

        Spacer(Modifier.height(12.dp))

        OutlinedTextField(
            value = url,
            onValueChange = { url = it },
            label = { Text("Website URL (e.g. https://github.com)") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("editor_url_input"),
        )

        Spacer(Modifier.height(12.dp))

        OutlinedTextField(
            value = packageName,
            onValueChange = { packageName = it },
            label = { Text("Android App Package (optional, for Autofill)") },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("editor_package_input"),
        )

        Spacer(Modifier.height(12.dp))

        OutlinedTextField(
            value = notes,
            onValueChange = { notes = it },
            label = { Text("Encrypted Notes") },
            minLines = 3,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("editor_notes_input"),
        )

        Spacer(Modifier.height(80.dp))
    }
}
