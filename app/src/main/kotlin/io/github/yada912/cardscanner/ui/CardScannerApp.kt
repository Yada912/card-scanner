package io.github.yada912.cardscanner.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.yada912.cardscanner.model.EMoneyEvent
import io.github.yada912.cardscanner.model.ScanEvent
import io.github.yada912.cardscanner.model.WriteEvent
import io.github.yada912.cardscanner.system.CardScannerSystem
import io.github.yada912.cardscanner.ui.components.OledBottomNavBar
import io.github.yada912.cardscanner.ui.config.UiConfigRepository
import io.github.yada912.cardscanner.ui.feedback.FeedbackCue
import io.github.yada912.cardscanner.ui.navigation.AppNavigator
import io.github.yada912.cardscanner.ui.navigation.PlatformBridge
import io.github.yada912.cardscanner.ui.navigation.SubRoute
import io.github.yada912.cardscanner.ui.screens.emoney.EMoneyTabScreen
import io.github.yada912.cardscanner.ui.screens.emulate.EmulateTabScreen
import io.github.yada912.cardscanner.ui.screens.scan.RawTagSessionScreen
import io.github.yada912.cardscanner.ui.screens.scan.ScanTabScreen
import io.github.yada912.cardscanner.ui.screens.system.JsonConfigEditorScreen
import io.github.yada912.cardscanner.ui.screens.system.SystemTabScreen
import io.github.yada912.cardscanner.ui.screens.vault.AssetRollCallScreen
import io.github.yada912.cardscanner.ui.screens.vault.CardDetailScreen
import io.github.yada912.cardscanner.ui.screens.vault.FullVaultScreen
import io.github.yada912.cardscanner.ui.screens.vault.MifareKeysScreen
import io.github.yada912.cardscanner.ui.screens.vault.ProtocolLabScreen
import io.github.yada912.cardscanner.ui.screens.vault.TransferHubScreen
import io.github.yada912.cardscanner.ui.screens.vault.VaultTabScreen
import io.github.yada912.cardscanner.ui.screens.write.WriteTabScreen
import io.github.yada912.cardscanner.ui.theme.CardScannerTheme
import io.github.yada912.cardscanner.ui.theme.LocalOledMetrics
import io.github.yada912.cardscanner.ui.theme.LocalOledPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharedFlow

@Composable
fun CardScannerApp(
    system: CardScannerSystem,
    configRepository: UiConfigRepository,
    platformBridge: PlatformBridge,
    externalNotifications: SharedFlow<Pair<String, Boolean>>,
    externalActions: SharedFlow<Pair<String?, String?>>,
) {
    val uiConfig by configRepository.config.collectAsStateWithLifecycle()
    val visibleTabs = remember(uiConfig.navigation) {
        uiConfig.navigation.order.filter { it !in uiConfig.navigation.hiddenTabs }.ifEmpty { listOf("system") }
    }
    val initialTab = remember {
        val pref = uiConfig.navigation.startTab
        if (pref in visibleTabs) pref else visibleTabs.firstOrNull() ?: "scan"
    }
    val navigator = remember { AppNavigator(initialTab = initialTab) }

    LaunchedEffect(visibleTabs) {
        if (navigator.selectedTab !in visibleTabs) {
            navigator.selectedTab = visibleTabs.firstOrNull() ?: "system"
        }
    }

    LaunchedEffect(externalNotifications) {
        externalNotifications.collect { (msg, isError) ->
            navigator.showMessage(msg, isError)
        }
    }

    LaunchedEffect(externalActions) {
        externalActions.collect { (tab, autoAction) ->
            if (!tab.isNullOrBlank() && tab in visibleTabs) {
                navigator.selectTab(tab)
            }
            when (autoAction) {
                "start_emoney" -> {
                    navigator.selectTab("emoney")
                    system.eMoney.startBalanceCheck(continuous = true, autoSaveToVault = true)
                }
                "start_scan" -> {
                    navigator.selectTab("scan")
                    system.scan.startScan()
                }
            }
        }
    }

    // Global feedback & widget refresh hooks
    LaunchedEffect(system) {
        system.scan.events.collect { ev ->
            val fb = configRepository.config.value.feedback
            when (ev) {
                is ScanEvent.TagDetected -> platformBridge.triggerFeedback(FeedbackCue.TAG_DETECTED, fb.hapticsEnabled, fb.soundEnabled)
                is ScanEvent.CardReadSuccess -> {
                    val cue = if (ev.signatureMatches.isNotEmpty()) FeedbackCue.RECOGNIZED else FeedbackCue.SUCCESS
                    platformBridge.triggerFeedback(cue, fb.hapticsEnabled, fb.soundEnabled)
                    if (ev.card.eMoney != null) {
                        platformBridge.refreshWidgets()
                        if (configRepository.config.value.eMoney.autoRouteOnNfcTap && navigator.selectedTab == "scan" && navigator.subRoute == null) {
                            navigator.navigateToEMoney(ev.card.id)
                        }
                    }
                }
                is ScanEvent.ReadFailed -> platformBridge.triggerFeedback(FeedbackCue.ERROR, fb.hapticsEnabled, fb.soundEnabled)
            }
        }
    }

    LaunchedEffect(system) {
        system.eMoney.events.collect { ev ->
            val fb = configRepository.config.value.feedback
            when (ev) {
                is EMoneyEvent.CardDetected -> platformBridge.triggerFeedback(FeedbackCue.TAG_DETECTED, fb.hapticsEnabled, fb.soundEnabled)
                is EMoneyEvent.BalanceReadSuccess -> {
                    val em = ev.card.eMoney
                    val isLow = em?.lowBalanceThresholdMinorUnits != null &&
                        em.balanceMinorUnits <= em.lowBalanceThresholdMinorUnits!!
                    val cue = if (isLow) FeedbackCue.LOW_BALANCE else FeedbackCue.SUCCESS
                    platformBridge.triggerFeedback(cue, fb.hapticsEnabled, fb.soundEnabled)
                    platformBridge.refreshWidgets()
                }
                is EMoneyEvent.NotAnEMoneyCard,
                is EMoneyEvent.ReadFailed,
                -> platformBridge.triggerFeedback(FeedbackCue.ERROR, fb.hapticsEnabled, fb.soundEnabled)
            }
        }
    }

    LaunchedEffect(system) {
        system.write.events.collect { ev ->
            val fb = configRepository.config.value.feedback
            when (ev) {
                is WriteEvent.ReadyForTag -> platformBridge.triggerFeedback(FeedbackCue.ARMED, fb.hapticsEnabled, fb.soundEnabled)
                is WriteEvent.Completed -> platformBridge.triggerFeedback(FeedbackCue.SUCCESS, fb.hapticsEnabled, fb.soundEnabled)
                is WriteEvent.Failed -> platformBridge.triggerFeedback(FeedbackCue.ERROR, fb.hapticsEnabled, fb.soundEnabled)
            }
        }
    }

    LaunchedEffect(navigator.snackbarMessage) {
        if (navigator.snackbarMessage != null) {
            delay(3200)
            navigator.clearMessage()
        }
    }

    BackHandler(enabled = navigator.subRoute != null) {
        navigator.popSubRoute()
    }

    CardScannerTheme(config = uiConfig) {
        val palette = LocalOledPalette.current
        val metrics = LocalOledMetrics.current

        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.background)
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                when (val sub = navigator.subRoute) {
                    SubRoute.FullVault -> FullVaultScreen(system = system, navigator = navigator)
                    is SubRoute.CardDetail -> CardDetailScreen(
                        cardId = sub.cardId,
                        system = system,
                        navigator = navigator,
                        platform = platformBridge,
                    )
                    SubRoute.MifareKeys -> MifareKeysScreen(
                        system = system,
                        navigator = navigator,
                        platform = platformBridge,
                    )
                    SubRoute.TransferHub -> TransferHubScreen(
                        system = system,
                        navigator = navigator,
                        platform = platformBridge,
                    )
                    SubRoute.JsonConfigEditor -> JsonConfigEditorScreen(
                        configRepository = configRepository,
                        navigator = navigator,
                        platform = platformBridge,
                    )
                    SubRoute.RawTagSession -> RawTagSessionScreen(
                        system = system,
                        navigator = navigator,
                        platform = platformBridge,
                    )
                    is SubRoute.ProtocolLab -> ProtocolLabScreen(
                        system = system,
                        navigator = navigator,
                        initialHex = sub.initialHex,
                        initialCardId = sub.initialCardId,
                    )
                    SubRoute.AssetRollCall -> AssetRollCallScreen(
                        system = system,
                        navigator = navigator,
                    )
                    null -> when (navigator.selectedTab) {
                        "scan" -> ScanTabScreen(system = system, navigator = navigator, platform = platformBridge)
                        "emoney" -> EMoneyTabScreen(system = system, navigator = navigator, platform = platformBridge)
                        "write" -> WriteTabScreen(system = system, navigator = navigator, platform = platformBridge)
                        "emulate" -> EmulateTabScreen(system = system, navigator = navigator)
                        "vault" -> VaultTabScreen(system = system, navigator = navigator)
                        else -> SystemTabScreen(
                            system = system,
                            configRepository = configRepository,
                            navigator = navigator,
                            platform = platformBridge,
                        )
                    }
                }

                navigator.snackbarMessage?.let { msg ->
                    val toastColor = if (navigator.snackbarIsError) palette.error else palette.accent
                    val shape = RoundedCornerShape(metrics.cornerRadius)
                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 16.dp, vertical = 12.dp)
                            .fillMaxWidth()
                            .clip(shape)
                            .background(palette.surface)
                            .border(metrics.outlineWidth, toastColor, shape)
                            .clickable { navigator.clearMessage() }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textPrimary,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            OledBottomNavBar(
                selectedTab = navigator.selectedTab,
                onSelectTab = { navigator.selectTab(it) },
            )
        }
    }
}
