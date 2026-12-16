package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.LocalKasaStrings
import com.example.ui.theme.CdfCobalt
import com.example.ui.theme.OverdueCrimson
import com.example.ui.theme.PromiseAmber
import com.example.ui.theme.SovereignGold
import com.example.ui.theme.UsdEmerald

/**
 * Master Financial Target Component:
 * Tracks the 90-Day Cash Accumulation Target ($5,000 Cash in Hand) strictly adhering to:
 * - Actual cash collected and on hand only (excluding stock, promises, and future receivables).
 * - Milestones: Day 30 ($1,500), Day 60 ($3,200), Day 90 ($5,000).
 * - Deficit calculation and strict currency isolation.
 */
@Composable
fun FinancialMasterTargetCard(
    currentCashUsd: Double,
    currentCashCdf: Double,
    stockCostValueUsd: Double = 0.0,
    activeReceivablesUsd: Double = 0.0,
    modifier: Modifier = Modifier
) {
    val strings = LocalKasaStrings.current
    val isArabic = strings.navHome == "الرئيسية"
    val targetUsd = 5000.0
    val safeCashUsd = currentCashUsd.coerceAtLeast(0.0)
    val progressFraction = (safeCashUsd / targetUsd).toFloat().coerceIn(0f, 1f)
    val gapUsd = (targetUsd - safeCashUsd).coerceAtLeast(0.0)

    val milestoneDay30 = 1500.0
    val milestoneDay60 = 3200.0
    val milestoneDay90 = 5000.0

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("master_financial_target_card"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.5.dp, SovereignGold.copy(alpha = 0.65f)),
        shape = MaterialTheme.shapes.large
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header: Flag + Title + Target
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(SovereignGold.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Flag,
                            contentDescription = "Target",
                            tint = SovereignGold,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column {
                        Text(
                            text = strings.masterTargetTitle,
                            style = MaterialTheme.typography.titleMedium,
                            color = SovereignGold,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = strings.masterTargetDesc,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Text(
                    text = "$5,000 USD",
                    style = MaterialTheme.typography.titleLarge,
                    color = SovereignGold,
                    fontWeight = FontWeight.ExtraBold
                )
            }

            // Progress Bar & Percentage
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isArabic) {
                            "المتحقق: ${formatUsd(safeCashUsd)} (${(progressFraction * 100).toInt()}%)"
                        } else {
                            "Réalisé : ${formatUsd(safeCashUsd)} (${(progressFraction * 100).toInt()}%)"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (safeCashUsd >= targetUsd) UsdEmerald else SovereignGold,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (gapUsd > 0.0) {
                            "${strings.masterTargetGap}: ${formatUsd(gapUsd)}"
                        } else {
                            if (isArabic) "🎉 تم بلوغ الهدف بالكامل!" else "🎉 Objectif 5 000 $ atteint !"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (gapUsd > 0.0) OverdueCrimson else UsdEmerald,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.testTag("target_gap_text")
                    )
                }

                LinearProgressIndicator(
                    progress = { progressFraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .testTag("target_progress_bar"),
                    color = if (safeCashUsd >= targetUsd) UsdEmerald else SovereignGold,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant
                )
            }

            // 3 Milestones: Day 30 ($1,500), Day 60 ($3,200), Day 90 ($5,000)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                    .padding(8.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                MilestoneItem(
                    label = if (isArabic) "يوم 30" else "J30",
                    targetAmount = milestoneDay30,
                    currentAmount = safeCashUsd,
                    isArabic = isArabic
                )
                MilestoneItem(
                    label = if (isArabic) "يوم 60" else "J60",
                    targetAmount = milestoneDay60,
                    currentAmount = safeCashUsd,
                    isArabic = isArabic
                )
                MilestoneItem(
                    label = if (isArabic) "يوم 90" else "J90",
                    targetAmount = milestoneDay90,
                    currentAmount = safeCashUsd,
                    isArabic = isArabic
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f))

            // Dual Currency On-Hand Summary & Strict Accounting Exclusions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = if (isArabic) "الكاش الفعلي في اليد" else "Liquidités réelles en main",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = formatUsd(safeCashUsd),
                            style = MaterialTheme.typography.titleMedium,
                            color = UsdEmerald,
                            fontWeight = FontWeight.Bold
                        )
                        Text(text = "·", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(
                            text = formatCdf(currentCashCdf),
                            style = MaterialTheme.typography.titleMedium,
                            color = CdfCobalt,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                // Strict rules badge
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(PromiseAmber.copy(alpha = 0.12f))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (isArabic) "أموال محصلة فقط" else "Cash perçu uniquement",
                        style = MaterialTheme.typography.labelSmall,
                        color = PromiseAmber,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Accounting rule reminder: inventory & receivables excluded from cash
            if (stockCostValueUsd > 0.0 || activeReceivablesUsd > 0.0) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = if (isArabic) {
                            "تنبيه محاسبي: المخزون (${formatUsd(stockCostValueUsd)}) والديون (${formatUsd(activeReceivablesUsd)}) مستثناة تماماً من رصيد الكاش."
                        } else {
                            "Règle : Stock (${formatUsd(stockCostValueUsd)}) et créances (${formatUsd(activeReceivablesUsd)}) exclus du cash en main."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun MilestoneItem(
    label: String,
    targetAmount: Double,
    currentAmount: Double,
    isArabic: Boolean
) {
    val reached = currentAmount >= targetAmount
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(
            imageVector = if (reached) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
            contentDescription = null,
            tint = if (reached) UsdEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp)
        )
        Column {
            Text(
                text = "$label: ${formatUsd(targetAmount)}",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (reached) FontWeight.Bold else FontWeight.Normal,
                color = if (reached) UsdEmerald else MaterialTheme.colorScheme.onSurface
            )
            if (!reached) {
                val needed = targetAmount - currentAmount
                Text(
                    text = if (isArabic) "باقي ${formatUsd(needed)}" else "Reste ${formatUsd(needed)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
