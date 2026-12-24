package io.github.yada912.cardscanner.ui.config

data class UiConfigPreset(
    val id: String,
    val title: String,
    val description: String,
    val config: UiConfig,
)

object UiConfigPresets {
    val ALL: List<UiConfigPreset> = listOf(
        UiConfigPreset(
            id = "oled_green",
            title = "OLED Signal Green",
            description = "Default high-contrast pure black theme",
            config = UiConfig.default(),
        ),
        UiConfigPreset(
            id = "tactical_amber",
            title = "Tactical Amber",
            description = "Low-glare warm amber accent",
            config = UiConfig(
                theme = ThemeConfig(accent = "#FFB300", warning = "#FF9500"),
            ),
        ),
        UiConfigPreset(
            id = "terminal_cyan",
            title = "Terminal Cyan",
            description = "Crisp protocol lab cyan accent",
            config = UiConfig(
                theme = ThemeConfig(accent = "#00E5FF"),
                geometry = GeometryConfig(cornerRadiusDp = 6f, contentDensity = "compact"),
            ),
        ),
        UiConfigPreset(
            id = "stealth_mono",
            title = "Stealth Monochrome",
            description = "Strict black, gray & pure white",
            config = UiConfig(
                theme = ThemeConfig(accent = "#FFFFFF", surface = "#080808", outline = "#2A2A2A"),
                geometry = GeometryConfig(cornerRadiusDp = 4f),
            ),
        ),
        UiConfigPreset(
            id = "commuter_mode",
            title = "Commuter / E-Money",
            description = "Hides Write & Emulate, starts on E-Money",
            config = UiConfig(
                theme = ThemeConfig(accent = "#00E676"),
                navigation = NavigationConfig(
                    order = listOf("emoney", "scan", "vault", "system", "write", "emulate"),
                    hiddenTabs = listOf("write", "emulate"),
                    showLabels = true,
                    startTab = "emoney",
                ),
                eMoney = EMoneyUiConfig(autoRouteOnNfcTap = true),
            ),
        ),
        UiConfigPreset(
            id = "high_legibility",
            title = "High-Legibility",
            description = "Larger text, buttons & detailed lists",
            config = UiConfig(
                typography = TypographyConfig(textScale = 1.2f, monoScale = 1.1f, monoDumpFontSizeSp = 13f),
                geometry = GeometryConfig(buttonScale = 1.15f, contentDensity = "spacious", containerPaddingDp = 16f),
                layouts = LayoutsConfig(vaultPreviewMode = "list-detailed", vaultFullPageMode = "list-detailed"),
                navigation = NavigationConfig(compactNavAutoHideLabels = true),
            ),
        ),
    )
}
