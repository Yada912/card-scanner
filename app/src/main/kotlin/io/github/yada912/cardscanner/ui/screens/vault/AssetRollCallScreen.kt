package io.github.yada912.cardscanner.ui.screens.vault

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.yada912.cardscanner.model.CardFilter
import io.github.yada912.cardscanner.model.ScanEvent
import io.github.yada912.cardscanner.model.ScanSessionConfig
import io.github.yada912.cardscanner.model.ScanSessionState
import io.github.yada912.cardscanner.model.assetProfile
import io.github.yada912.cardscanner.system.CardScannerSystem
import io.github.yada912.cardscanner.ui.components.OledCard
import io.github.yada912.cardscanner.ui.components.OledOutlinedButton
import io.github.yada912.cardscanner.ui.components.OledPillChip
import io.github.yada912.cardscanner.ui.components.OledPrimaryButton
import io.github.yada912.cardscanner.ui.components.OledSectionHeader
import io.github.yada912.cardscanner.ui.components.OledStatusBadge
import io.github.yada912.cardscanner.ui.components.OledTopHeader
import io.github.yada912.cardscanner.ui.navigation.AppNavigator
import io.github.yada912.cardscanner.ui.navigation.SubRoute
import io.github.yada912.cardscanner.ui.theme.LocalOledMetrics
import io.github.yada912.cardscanner.ui.theme.LocalOledPalette
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun AssetRollCallScreen(
    system: CardScannerSystem,
    navigator: AppNavigator,
) {
    val palette = LocalOledPalette.current
    val metrics = LocalOledMetrics.current
    val scope = rememberCoroutineScope()

    val allCards by remember(system) {
        system.vault.observeCards(CardFilter(includeArchived = false))
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    val collections by remember(system) {
        system.vault.observeCollections()
    }.collectAsStateWithLifecycle(initialValue = emptyList())
    val sessionState by system.scan.sessionState.collectAsStateWithLifecycle()

    var selectedCollectionId by rememberSaveable { mutableStateOf<String?>(null) }
    val checkedIds = remember { mutableStateMapOf<String, Long>() }

    val targetCards = remember(allCards, collections, selectedCollectionId) {
        if (selectedCollectionId != null) {
            val col = collections.firstOrNull { it.id == selectedCollectionId }
            val idSet = col?.cardIds?.toSet().orEmpty()
            allCards.filter { it.id in idSet }
        } else {
            allCards.filter { it.assetProfile().enabled }.ifEmpty { allCards }
        }
    }

    LaunchedEffect(system) {
        system.scan.events.collect { ev ->
            if (ev is ScanEvent.CardReadSuccess) {
                val hitId = ev.signatureMatches.firstOrNull()?.matchedCardId ?: ev.card.id
                checkedIds[hitId] = System.currentTimeMillis()
            }
        }
    }

    val isScanning = sessionState == ScanSessionState.ARMED_WAITING_FOR_TAG ||
        sessionState == ScanSessionState.READING_TAG
    val foundCount = targetCards.count { checkedIds.containsKey(it.id) }
    val missingCount = (targetCards.size - foundCount).coerceAtLeast(0)
    val timeFmt = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background),
    ) {
        OledTopHeader(
            title = "Asset Roll-Call",
            subtitle = "$foundCount found · $missingCount missing",
            onBack = {
                scope.launch { if (isScanning) system.scan.stopScan() }
                navigator.popSubRoute()
            },
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(metrics.containerPadding),
            verticalArrangement = Arrangement.spacedBy(metrics.sectionSpacing),
        ) {
            item {
                OledCard(borderColor = if (isScanning) palette.accent else palette.outline) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column {
                            Text("Pack Check", style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                            Text(
                                text = "Tap each tagged key, badge, or gear item to check it off.",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary,
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (isScanning) {
                            OledOutlinedButton(
                                text = "Stop Roll-Call",
                                iconKey = "action_stop",
                                fallbackSymbol = "stop.circle",
                                borderColor = palette.accent,
                                tint = palette.accent,
                                modifier = Modifier.weight(1f),
                                onClick = { scope.launch { system.scan.stopScan() } },
                            )
                        } else {
                            OledPrimaryButton(
                                text = "Start Roll-Call",
                                iconKey = "action_rollcall",
                                fallbackSymbol = "checklist",
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    scope.launch {
                                        system.scan.startScan(
                                            ScanSessionConfig(
                                                autoSaveToVault = false,
                                                continuousMode = true,
                                                readMifareClassicSectors = false,
                                                readEMoneyBalance = false,
                                                dedupCooldownMs = 1500L,
                                            ),
                                        )
                                    }
                                },
                            )
                        }
                        OledOutlinedButton(
                            text = "Reset",
                            onClick = { checkedIds.clear() },
                        )
                    }
                }
            }

            if (collections.isNotEmpty()) {
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OledPillChip("Tracked Assets", selectedCollectionId == null, { selectedCollectionId = null })
                        collections.forEach { col ->
                            OledPillChip(col.name, selectedCollectionId == col.id, { selectedCollectionId = col.id })
                        }
                    }
                }
            }

            item {
                OledSectionHeader("Checklist (${targetCards.size} item(s))")
            }

            items(targetCards, key = { it.id }) { card ->
                val foundAt = checkedIds[card.id]
                val profile = card.assetProfile()
                OledCard(
                    borderColor = if (foundAt != null) palette.accent else palette.outline,
                    onClick = { navigator.openSubRoute(SubRoute.CardDetail(card.id)) },
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(card.name, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                            Text(
                                text = listOfNotNull(
                                    card.uidHex?.let { "UID $it" },
                                    profile.location.takeIf { it.isNotBlank() },
                                    profile.owner.takeIf { it.isNotBlank() },
                                ).joinToString(" · ").ifBlank { card.category.name },
                                style = metrics.monoTextStyle,
                                color = palette.textSecondary,
                            )
                        }
                        OledStatusBadge(
                            text = if (foundAt != null) "FOUND ${timeFmt.format(Date(foundAt))}" else "MISSING",
                            color = if (foundAt != null) palette.accent else palette.warning,
                        )
                    }
                }
            }
        }
    }
}
