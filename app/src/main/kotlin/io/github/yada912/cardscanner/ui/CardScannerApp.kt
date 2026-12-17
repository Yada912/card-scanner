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
import io.github.yada912.cardscanner.system.CardScannerSystem
import io.github.yada912.cardscanner.ui.components.OledBottomNavBar
import io.github.yada912.cardscanner.ui.config.UiConfigRepository
import io.github.yada912.cardscanner.ui.navigation.AppNavigator
import io.github.yada912.cardscanner.ui.navigation.PlatformBridge
import io.github.yada912.cardscanner.ui.navigation.SubRoute
import io.github.yada912.cardscanner.ui.screens.emulate.EmulateTabScreen
import io.github.yada912.cardscanner.ui.screens.scan.RawTagSessionScreen
import io.github.yada912.cardscanner.ui.screens.scan.ScanTabScreen
import io.github.yada912.cardscanner.ui.screens.system.JsonConfigEditorScreen
import io.github.yada912.cardscanner.ui.screens.system.SystemTabScreen
import io.github.yada912.cardscanner.ui.screens.vault.CardDetailScreen
import io.github.yada912.cardscanner.ui.screens.vault.FullVaultScreen
import io.github.yada912.cardscanner.ui.screens.vault.MifareKeysScreen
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
) {
    val uiConfig by configRepository.config.collectAsStateWithLifecycle()
    val visibleTabs = remember(uiConfig.navigation) {
        uiConfig.navigation.order.filter { it !in uiConfig.navigation.hiddenTabs }.ifEmpty { listOf("system") }
    }
    val navigator = remember { AppNavigator(initialTab = visibleTabs.firstOrNull() ?: "scan") }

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
                    SubRoute.MifareKeys -> MifareKeysScreen(system = system, navigator = navigator)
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
                    SubRoute.RawTagSession -> RawTagSessionScreen(system = system, navigator = navigator)
                    null -> when (navigator.selectedTab) {
                        "scan" -> ScanTabScreen(system = system, navigator = navigator, platform = platformBridge)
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
