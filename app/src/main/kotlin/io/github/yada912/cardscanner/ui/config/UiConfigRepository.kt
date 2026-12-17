package io.github.yada912.cardscanner.ui.config

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

class UiConfigRepository(
    context: Context,
    private val knownSymbolNames: Set<String> = emptySet(),
) {
    private val configFile = File(context.filesDir, "ui_config.json")
    private val _config = MutableStateFlow(loadInitial())
    val config: StateFlow<UiConfig> = _config.asStateFlow()

    private fun loadInitial(): UiConfig {
        if (!configFile.exists()) return UiConfig.default()
        val raw = runCatching { configFile.readText(Charsets.UTF_8) }.getOrNull() ?: return UiConfig.default()
        val validation = UiConfigValidator.validate(raw, knownSymbolNames)
        return validation.config ?: UiConfig.default()
    }

    fun update(transform: (UiConfig) -> UiConfig) {
        val candidate = UiConfigValidator.normalizeConfig(transform(_config.value))
        val validation = UiConfigValidator.validateConfig(candidate, knownSymbolNames)
        val valid = validation.config ?: return
        _config.value = valid
        persist(valid)
    }

    fun applyRawJson(rawJson: String): UiConfigValidationResult {
        val validation = UiConfigValidator.validate(rawJson, knownSymbolNames)
        val normalized = validation.config
        if (validation.isValid && normalized != null) {
            _config.value = normalized
            persist(normalized)
        }
        return validation
    }

    fun resetToDefault(): UiConfig {
        val def = UiConfig.default()
        _config.value = def
        persist(def)
        return def
    }

    fun exportRawJson(): String = UiConfigCodec.encode(_config.value)

    private fun persist(config: UiConfig) {
        runCatching {
            configFile.writeText(UiConfigCodec.encode(config), Charsets.UTF_8)
        }
    }
}
