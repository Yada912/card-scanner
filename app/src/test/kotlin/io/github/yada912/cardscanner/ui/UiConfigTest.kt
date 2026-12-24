package io.github.yada912.cardscanner.ui

import io.github.yada912.cardscanner.ui.config.UiConfig
import io.github.yada912.cardscanner.ui.config.UiConfigCodec
import io.github.yada912.cardscanner.ui.config.UiConfigValidator
import io.github.yada912.cardscanner.ui.icons.SfIconRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UiConfigTest {

    @Test
    fun parsesSampleSchemaFromSpecificationVerbatim() {
        val sampleJson = """
            {
              "version": "1.0",
              "theme": {
                "background": "#000000",
                "surface": "#0E0E0E",
                "outline": "#262626",
                "textPrimary": "#FFFFFF",
                "textSecondary": "#8E8E93",
                "accent": "#00E676"
              },
              "typography": {
                "sansFont": "Inter",
                "monoFont": "JetBrains Mono",
                "textScale": 1.0,
                "monoScale": 0.95
              },
              "geometry": {
                "buttonScale": 1.0,
                "cornerRadiusDp": 12,
                "outlineWidthDp": 1.0,
                "contentDensity": "compact"
              },
              "layouts": {
                "vaultPreviewMode": "grid-2col",
                "vaultPreviewLimit": 4,
                "vaultFullPageMode": "grid-2col",
                "emulationSlotsPerRow": 2,
                "scanHistoryLimit": 10
              },
              "navigation": {
                "order": ["scan", "write", "emulate", "vault", "system"],
                "showLabels": true,
                "headerAlignment": "left"
              },
              "icons": {
                "tab_scan": "wave.3.right.circle",
                "tab_write": "square.and.pencil",
                "tab_emulate": "creditcard.fill",
                "tab_vault": "externaldrive.fill",
                "tab_system": "gearshape.fill",
                "action_clone": "doc.on.doc",
                "action_erase": "trash",
                "action_lock": "lock.fill"
              }
            }
        """.trimIndent()

        val result = UiConfigValidator.validate(sampleJson, SfIconRegistry.allSymbols.keys)
        assertTrue("Expected sample JSON to be valid, errors=${result.errors}", result.isValid)
        assertTrue("Expected zero icon warnings, got=${result.warnings}", result.warnings.isEmpty())
        val cfg = result.config
        assertNotNull(cfg)
        assertEquals("#00E676", cfg!!.theme.accent)
        assertEquals(4, cfg.layouts.vaultPreviewLimit)
        assertEquals("wave.3.right.circle", cfg.icons["tab_scan"])
        // Normalization retains remaining default icon keys
        assertTrue(cfg.icons.containsKey("action_terminal"))
    }

    @Test
    fun rejectsInvalidColorsScalesAndHiddenSystemTab() {
        val invalidJson = """
            {
              "version": "1.0",
              "theme": {
                "background": "black",
                "accent": "#ZZZZZZ"
              },
              "typography": {
                "textScale": 3.0
              },
              "geometry": {
                "cornerRadiusDp": 99
              },
              "navigation": {
                "order": ["scan", "unknown_tab"],
                "hiddenTabs": ["system"]
              }
            }
        """.trimIndent()

        val result = UiConfigValidator.validate(invalidJson, SfIconRegistry.allSymbols.keys)
        assertFalse(result.isValid)
        assertTrue(result.errors.any { it.contains("theme.background") })
        assertTrue(result.errors.any { it.contains("theme.accent") })
        assertTrue(result.errors.any { it.contains("textScale") })
        assertTrue(result.errors.any { it.contains("cornerRadiusDp") })
        assertTrue(result.errors.any { it.contains("unknown_tab") })
        assertTrue(result.errors.any { it.contains("system") })
    }

    @Test
    fun roundTripSerializationPreservesDefaultConfig() {
        val original = UiConfig.default()
        val encoded = UiConfigCodec.encode(original)
        val result = UiConfigValidator.validate(encoded, SfIconRegistry.allSymbols.keys)
        assertTrue(result.isValid)
        assertEquals(original, result.config)
    }

    @Test
    fun allDefaultIconKeysExistInSfIconRegistry() {
        val known = SfIconRegistry.allSymbols.keys
        UiConfig.defaultIcons().forEach { (key, symbolName) ->
            assertTrue("Default iconKey '$key' -> '$symbolName' missing from SfIconRegistry", symbolName in known)
        }
    }

    @Test
    fun allCuratedPresetsPassValidation() {
        val known = SfIconRegistry.allSymbols.keys
        io.github.yada912.cardscanner.ui.config.UiConfigPresets.ALL.forEach { preset ->
            val res = UiConfigValidator.validateConfig(preset.config, known)
            assertTrue("Preset '${preset.id}' failed validation: ${res.errors}", res.isValid)
        }
    }
}
