package io.github.yada912.cardscanner.ui.config

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class UiConfig(
    val version: String = "1.0",
    val theme: ThemeConfig = ThemeConfig(),
    val typography: TypographyConfig = TypographyConfig(),
    val geometry: GeometryConfig = GeometryConfig(),
    val layouts: LayoutsConfig = LayoutsConfig(),
    val navigation: NavigationConfig = NavigationConfig(),
    val feedback: FeedbackConfig = FeedbackConfig(),
    val eMoney: EMoneyUiConfig = EMoneyUiConfig(),
    val icons: Map<String, String> = defaultIcons(),
) {
    companion object {
        val KNOWN_TABS = listOf("scan", "emoney", "write", "emulate", "vault", "system")
        val VALID_LAYOUT_MODES = setOf("grid-2col", "grid-3col", "list-compact", "list-detailed")
        val VALID_DENSITIES = setOf("compact", "comfortable", "spacious")
        val VALID_HEADER_ALIGNMENTS = setOf("left", "center")

        fun default(): UiConfig = UiConfig()

        fun defaultIcons(): Map<String, String> = linkedMapOf(
            "tab_scan" to "wave.3.right.circle",
            "tab_emoney" to "banknote",
            "tab_write" to "square.and.pencil",
            "tab_emulate" to "creditcard.fill",
            "tab_vault" to "externaldrive.fill",
            "tab_system" to "gearshape.fill",
            "action_topup" to "arrow.up.right.square",
            "action_receipt" to "doc.text",
            "status_signature" to "tag",
            "status_low_balance" to "bell",
            "action_clone" to "doc.on.doc",
            "action_erase" to "trash",
            "action_lock" to "lock.fill",
            "action_scan" to "antenna.radiowaves.left.and.right",
            "action_stop" to "stop.circle",
            "action_emulate" to "play.circle",
            "action_save" to "square.and.arrow.down",
            "action_export" to "square.and.arrow.up",
            "action_import" to "square.and.arrow.down",
            "action_share" to "arrow.left.arrow.right",
            "action_edit" to "square.and.pencil",
            "action_diff" to "arrow.left.arrow.right",
            "action_history" to "clock.arrow.circlepath",
            "action_keys" to "key",
            "action_terminal" to "terminal",
            "action_refresh" to "arrow.clockwise",
            "action_settings" to "slider.horizontal.3",
            "action_add" to "plus",
            "action_delete" to "trash",
            "action_copy" to "doc.on.doc",
            "action_search" to "magnifyingglass",
            "action_back" to "chevron.left",
            "action_chevron_right" to "chevron.right",
            "card_default" to "creditcard",
            "collection_default" to "folder",
            "status_ready" to "checkmark.circle",
            "status_warn" to "exclamationmark.triangle",
            "status_error" to "xmark.circle",
            "action_qr" to "qrcode",
            "action_lab" to "wrench.and.screwdriver",
            "action_rollcall" to "checklist",
            "action_trigger" to "bolt.fill",
            "status_audit" to "shield.checkmark",
            "info_chip" to "cpu",
        )
    }
}

@Serializable
data class ThemeConfig(
    val background: String = "#000000",
    val surface: String = "#0E0E0E",
    val outline: String = "#262626",
    val textPrimary: String = "#FFFFFF",
    val textSecondary: String = "#8E8E93",
    val accent: String = "#00E676",
    val error: String = "#FF453A",
    val warning: String = "#FFB300",
)

@Serializable
data class TypographyConfig(
    val sansFont: String = "Inter",
    val monoFont: String = "JetBrains Mono",
    val textScale: Float = 1.0f,
    val monoScale: Float = 0.95f,
    val monoDumpFontSizeSp: Float = 12f,
    val letterSpacingSp: Float = 0f,
)

@Serializable
data class GeometryConfig(
    val buttonScale: Float = 1.0f,
    val cornerRadiusDp: Float = 12f,
    val outlineWidthDp: Float = 1.0f,
    val contentDensity: String = "compact",
    val containerPaddingDp: Float = 14f,
)

@Serializable
data class LayoutsConfig(
    val vaultPreviewMode: String = "grid-2col",
    val vaultPreviewLimit: Int = 4,
    val vaultFullPageMode: String = "grid-2col",
    val emulationSlotsPerRow: Int = 2,
    val scanHistoryLimit: Int = 10,
)

@Serializable
data class NavigationConfig(
    val order: List<String> = UiConfig.KNOWN_TABS,
    val hiddenTabs: List<String> = emptyList(),
    val showLabels: Boolean = true,
    val headerAlignment: String = "left",
    val startTab: String = "scan",
    val compactNavAutoHideLabels: Boolean = true,
)

@Serializable
data class FeedbackConfig(
    val hapticsEnabled: Boolean = true,
    val soundEnabled: Boolean = false,
)

@Serializable
data class EMoneyUiConfig(
    val customTopUpPackages: Map<String, String> = emptyMap(),
    val autoRouteOnNfcTap: Boolean = false,
)

object UiConfigCodec {
    val json: Json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
        isLenient = false
    }

    fun encode(config: UiConfig): String = json.encodeToString(config)

    fun decode(raw: String): UiConfig = json.decodeFromString(raw)
}

data class UiConfigValidationResult(
    val isValid: Boolean,
    val config: UiConfig?,
    val errors: List<String>,
    val warnings: List<String>,
)

object UiConfigValidator {
    private val hexRegex = Regex("^#([0-9A-Fa-f]{6}|[0-9A-Fa-f]{8})$")

    fun isValidHexColor(hex: String): Boolean = hexRegex.matches(hex.trim())

    fun validate(
        rawJson: String,
        knownSymbolNames: Set<String> = emptySet(),
    ): UiConfigValidationResult {
        val parsed = runCatching { UiConfigCodec.decode(rawJson) }.getOrElse { err ->
            return UiConfigValidationResult(
                isValid = false,
                config = null,
                errors = listOf("JSON syntax/schema error: ${err.message ?: "invalid JSON"}"),
                warnings = emptyList(),
            )
        }
        return validateConfig(parsed, knownSymbolNames)
    }

    fun validateConfig(
        config: UiConfig,
        knownSymbolNames: Set<String> = emptySet(),
    ): UiConfigValidationResult {
        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        fun checkColor(label: String, value: String) {
            if (!isValidHexColor(value)) {
                errors += "theme.$label must be #RRGGBB or #AARRGGBB (got '$value')"
            }
        }
        checkColor("background", config.theme.background)
        checkColor("surface", config.theme.surface)
        checkColor("outline", config.theme.outline)
        checkColor("textPrimary", config.theme.textPrimary)
        checkColor("textSecondary", config.theme.textSecondary)
        checkColor("accent", config.theme.accent)
        checkColor("error", config.theme.error)
        checkColor("warning", config.theme.warning)

        if (config.typography.textScale !in 0.8f..1.5f) {
            errors += "typography.textScale must be between 0.8 and 1.5"
        }
        if (config.typography.monoScale !in 0.8f..1.5f) {
            errors += "typography.monoScale must be between 0.8 and 1.5"
        }
        if (config.typography.monoDumpFontSizeSp !in 9f..18f) {
            errors += "typography.monoDumpFontSizeSp must be between 9 and 18"
        }
        if (config.typography.letterSpacingSp !in -1f..3f) {
            errors += "typography.letterSpacingSp must be between -1 and 3"
        }

        if (config.geometry.buttonScale !in 0.8f..1.4f) {
            errors += "geometry.buttonScale must be between 0.8 and 1.4"
        }
        if (config.geometry.cornerRadiusDp !in 0f..24f) {
            errors += "geometry.cornerRadiusDp must be between 0 and 24"
        }
        if (config.geometry.outlineWidthDp !in 0.5f..2.5f) {
            errors += "geometry.outlineWidthDp must be between 0.5 and 2.5"
        }
        if (config.geometry.containerPaddingDp !in 6f..28f) {
            errors += "geometry.containerPaddingDp must be between 6 and 28"
        }
        if (config.geometry.contentDensity !in UiConfig.VALID_DENSITIES) {
            errors += "geometry.contentDensity must be one of ${UiConfig.VALID_DENSITIES}"
        }

        if (config.layouts.vaultPreviewMode !in UiConfig.VALID_LAYOUT_MODES) {
            errors += "layouts.vaultPreviewMode must be one of ${UiConfig.VALID_LAYOUT_MODES}"
        }
        if (config.layouts.vaultFullPageMode !in UiConfig.VALID_LAYOUT_MODES) {
            errors += "layouts.vaultFullPageMode must be one of ${UiConfig.VALID_LAYOUT_MODES}"
        }
        if (config.layouts.vaultPreviewLimit !in 1..20) {
            errors += "layouts.vaultPreviewLimit must be between 1 and 20"
        }
        if (config.layouts.emulationSlotsPerRow !in 1..4) {
            errors += "layouts.emulationSlotsPerRow must be between 1 and 4"
        }
        if (config.layouts.scanHistoryLimit !in 1..200) {
            errors += "layouts.scanHistoryLimit must be between 1 and 200"
        }

        val unknownTabs = config.navigation.order.filterNot { it in UiConfig.KNOWN_TABS }
        if (unknownTabs.isNotEmpty()) {
            errors += "navigation.order contains unknown tab IDs: $unknownTabs"
        }
        val unknownHidden = config.navigation.hiddenTabs.filterNot { it in UiConfig.KNOWN_TABS }
        if (unknownHidden.isNotEmpty()) {
            errors += "navigation.hiddenTabs contains unknown tab IDs: $unknownHidden"
        }
        if ("system" in config.navigation.hiddenTabs) {
            errors += "navigation.hiddenTabs cannot hide 'system' tab"
        }
        val visibleTabs = config.navigation.order.filter { it in UiConfig.KNOWN_TABS && it !in config.navigation.hiddenTabs }
        if (visibleTabs.isEmpty()) {
            errors += "At least one navigation tab must remain visible"
        }
        if (config.navigation.headerAlignment !in UiConfig.VALID_HEADER_ALIGNMENTS) {
            errors += "navigation.headerAlignment must be 'left' or 'center'"
        }
        if (config.navigation.startTab !in UiConfig.KNOWN_TABS) {
            errors += "navigation.startTab must be one of ${UiConfig.KNOWN_TABS}"
        }

        if (knownSymbolNames.isNotEmpty()) {
            config.icons.forEach { (key, symbol) ->
                if (symbol !in knownSymbolNames) {
                    warnings += "icons['$key'] references unknown symbol '$symbol' (will use fallback)"
                }
            }
        }

        return UiConfigValidationResult(
            isValid = errors.isEmpty(),
            config = if (errors.isEmpty()) normalizeConfig(config) else null,
            errors = errors,
            warnings = warnings,
        )
    }

    /** Ensures partial configs (e.g. imported minimal JSON) retain default icon entries and complete tab order. */
    fun normalizeConfig(config: UiConfig): UiConfig {
        val mergedIcons = UiConfig.defaultIcons().toMutableMap().apply {
            putAll(config.icons)
        }
        val cleanOrder = buildList {
            config.navigation.order.filter { it in UiConfig.KNOWN_TABS }.forEach {
                if (it !in this) add(it)
            }
            UiConfig.KNOWN_TABS.forEach {
                if (it !in this) add(it)
            }
        }
        return config.copy(
            icons = mergedIcons,
            navigation = config.navigation.copy(
                order = cleanOrder,
                hiddenTabs = config.navigation.hiddenTabs.filter { it != "system" && it in UiConfig.KNOWN_TABS }.distinct(),
            ),
        )
    }
}
