package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentPasteOff
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.security.ClipboardCountdown
import com.example.security.PasswordStrength
import com.example.ui.theme.JetBrainsMonoFontFamily

@Composable
fun VaultMonogramBadge(
    title: String,
    size: Dp = 44.dp,
    inverted: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val letters = title.trim()
        .split(Regex("\\s+"))
        .filter { it.isNotBlank() }
        .take(2)
        .mapNotNull { it.firstOrNull()?.uppercaseChar() }
        .joinToString("")
        .ifBlank { "?" }

    Surface(
        modifier = modifier.size(size),
        shape = RoundedCornerShape(12.dp),
        color = if (inverted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(
            width = 1.dp,
            color = if (inverted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = letters,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontFamily = JetBrainsMonoFontFamily,
                    fontWeight = FontWeight.Bold,
                ),
                color = if (inverted) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
fun VaultArchitecturalEmblem(
    modifier: Modifier = Modifier,
    size: Dp = 76.dp,
) {
    val strokeColor = MaterialTheme.colorScheme.primary
    val subtleColor = MaterialTheme.colorScheme.outlineVariant
    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val w = this.size.width
            val h = this.size.height
            val inset = w * 0.08f
            val cut = w * 0.24f

            val oct = Path().apply {
                moveTo(inset + cut, inset)
                lineTo(w - inset - cut, inset)
                lineTo(w - inset, inset + cut)
                lineTo(w - inset, h - inset - cut)
                lineTo(w - inset - cut, h - inset)
                lineTo(inset + cut, h - inset)
                lineTo(inset, h - inset - cut)
                lineTo(inset, inset + cut)
                close()
            }
            drawPath(
                path = oct,
                color = subtleColor,
                style = Stroke(width = 2.dp.toPx(), join = StrokeJoin.Miter),
            )
            val innerInset = w * 0.16f
            val innerCut = w * 0.19f
            val innerOct = Path().apply {
                moveTo(innerInset + innerCut, innerInset)
                lineTo(w - innerInset - innerCut, innerInset)
                lineTo(w - innerInset, innerInset + innerCut)
                lineTo(w - innerInset, h - innerInset - innerCut)
                lineTo(w - innerInset - innerCut, h - innerInset)
                lineTo(innerInset + innerCut, h - innerInset)
                lineTo(innerInset, h - innerInset - innerCut)
                lineTo(innerInset, innerInset + innerCut)
                close()
            }
            drawPath(
                path = innerOct,
                color = strokeColor,
                style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Square),
            )
            // Subtle crosshair accent
            drawLine(
                color = subtleColor,
                start = Offset(w / 2f, 0f),
                end = Offset(w / 2f, inset * 0.8f),
                strokeWidth = 1.dp.toPx(),
            )
            drawLine(
                color = subtleColor,
                start = Offset(w / 2f, h - inset * 0.8f),
                end = Offset(w / 2f, h),
                strokeWidth = 1.dp.toPx(),
            )
        }
        Icon(
            imageVector = Icons.Default.Lock,
            contentDescription = "Password Vault Emblem",
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(size * 0.36f),
        )
    }
}

@Composable
fun MonochromeTag(
    text: String,
    inverted: Boolean = false,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = if (inverted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(
            width = 1.dp,
            color = if (inverted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) {
        Text(
            text = text.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = if (inverted) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
fun StrengthMeterBar(
    strength: PasswordStrength,
    entropyBits: Double? = null,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "STRENGTH // ${strength.label}",
                style = MaterialTheme.typography.labelSmall,
                color = if (strength.scoreStep <= 2) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
            )
            if (entropyBits != null) {
                Text(
                    text = "${entropyBits.toInt()} BITS",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            for (step in 1..5) {
                val active = step <= strength.scoreStep
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(5.dp)
                        .background(
                            color = if (active) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHighest
                            },
                            shape = RoundedCornerShape(2.dp),
                        )
                        .border(
                            width = if (active) 0.dp else 0.5.dp,
                            color = MaterialTheme.colorScheme.outlineVariant,
                            shape = RoundedCornerShape(2.dp),
                        ),
                )
            }
        }
    }
}

@Composable
fun ClipboardCountdownBanner(
    countdown: ClipboardCountdown?,
    onWipeNow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = countdown != null,
        enter = slideInVertically { it } + fadeIn(),
        exit = slideOutVertically { it } + fadeOut(),
        modifier = modifier,
    ) {
        if (countdown != null) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.inverseSurface,
                contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Default.ContentPasteOff,
                            contentDescription = "Clipboard timer",
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                text = "${countdown.label} copied",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.inverseOnSurface,
                            )
                            Text(
                                text = "AUTO-CLEARS IN ${countdown.remainingSeconds}S",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.inverseOnSurface.copy(alpha = 0.72f),
                            )
                        }
                    }
                    TextButton(
                        onClick = onWipeNow,
                        modifier = Modifier.testTag("clipboard_wipe_now_button"),
                    ) {
                        Text(
                            text = "WIPE",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.inverseOnSurface,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun VaultSectionHeader(
    eyebrow: String,
    title: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        Text(
            text = eyebrow.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
        )
    }
}
