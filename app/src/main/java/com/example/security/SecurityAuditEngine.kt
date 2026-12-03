package com.example.security

import com.example.model.VaultCredential

data class ReusedPasswordGroup(
    val fingerprint: String,
    val credentials: List<VaultCredential>,
)

data class VaultSecurityReport(
    val score: Int,
    val totalCount: Int,
    val weakItems: List<VaultCredential>,
    val reusedGroups: List<ReusedPasswordGroup>,
    val agingItems: List<VaultCredential>,
    val strongCount: Int,
) {
    val reusedItemCount: Int
        get() = reusedGroups.sumOf { it.credentials.size }
}

object SecurityAuditEngine {
    private const val AGING_THRESHOLD_MS = 180L * 24L * 60L * 60L * 1000L

    fun analyze(
        credentials: List<VaultCredential>,
        nowMs: Long = System.currentTimeMillis(),
    ): VaultSecurityReport {
        if (credentials.isEmpty()) {
            return VaultSecurityReport(
                score = 100,
                totalCount = 0,
                weakItems = emptyList(),
                reusedGroups = emptyList(),
                agingItems = emptyList(),
                strongCount = 0,
            )
        }

        val weakItems = credentials.filter { item ->
            val tier = PasswordGenerator.evaluateStrength(item.password)
            tier == PasswordStrength.WEAK || tier == PasswordStrength.FAIR
        }

        val reusedGroups = credentials
            .filter { it.password.isNotEmpty() }
            .groupBy { VaultCryptoManager.sha256Hex(it.password) }
            .filter { (_, group) -> group.size >= 2 }
            .map { (hash, group) -> ReusedPasswordGroup(hash.take(8), group) }

        val agingItems = credentials.filter { item ->
            item.passwordUpdatedAtMs > 0L && (nowMs - item.passwordUpdatedAtMs) > AGING_THRESHOLD_MS
        }

        val strongCount = credentials.count { item ->
            val tier = PasswordGenerator.evaluateStrength(item.password)
            tier == PasswordStrength.STRONG || tier == PasswordStrength.FORTIFIED
        }

        val total = credentials.size.toDouble()
        val weakPenalty = (weakItems.size / total) * 45.0
        val reusedPenalty = (reusedGroups.sumOf { it.credentials.size } / total) * 40.0
        val agingPenalty = (agingItems.size / total) * 15.0
        val score = (100.0 - weakPenalty - reusedPenalty - agingPenalty).toInt().coerceIn(0, 100)

        return VaultSecurityReport(
            score = score,
            totalCount = credentials.size,
            weakItems = weakItems,
            reusedGroups = reusedGroups,
            agingItems = agingItems,
            strongCount = strongCount,
        )
    }
}
