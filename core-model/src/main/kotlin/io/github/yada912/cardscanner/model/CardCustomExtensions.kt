package io.github.yada912.cardscanner.model

import kotlinx.serialization.Serializable

/**
 * Lightweight typed extensions stored inside [NfcCard.customFields] so new features
 * (signature match strategy, preferred refill app, asset tracking, local tap triggers)
 * remain 100% backward-compatible with existing Vault JSON exports and SQLite rows.
 */
object CardCustomKeys {
    const val KEY_SIG_STRATEGY = "sig_match_strategy"
    const val KEY_PREFERRED_REFILL = "preferred_refill_pkg"
    const val KEY_ASSET_ENABLED = "asset_enabled"
    const val KEY_ASSET_OWNER = "asset_owner"
    const val KEY_ASSET_LOCATION = "asset_location"
    const val KEY_ASSET_STATUS = "asset_status"
    const val KEY_ASSET_LAST_SEEN = "asset_last_seen"
    const val KEY_TAP_ACTION_TYPE = "tap_action_type"
    const val KEY_TAP_ACTION_VALUE = "tap_action_value"
    const val KEY_TAP_ACTION_LABEL = "tap_action_label"
}

@Serializable
enum class SignatureMatchStrategy(val label: String) {
    AUTO("Auto"),
    UID_AND_TECH("UID + Tech"),
    EMONEY_CARD_NO("E-Money #"),
    NDEF_HASH("NDEF Hash"),
    AID_SET("AID Set"),
}

@Serializable
enum class AssetStatus(val label: String) {
    CHECKED_IN("Checked In"),
    CHECKED_OUT("Checked Out"),
    LOANED("Loaned"),
}

@Serializable
enum class TapActionType(val label: String) {
    NONE("None"),
    LAUNCH_APP("Launch App"),
    COPY_TEXT("Copy Text"),
    ACTIVATE_HCE_SLOT("HCE Slot"),
    SHOW_NOTE("Show Note"),
}

@Serializable
data class AssetProfile(
    val enabled: Boolean = false,
    val owner: String = "",
    val location: String = "",
    val status: AssetStatus = AssetStatus.CHECKED_IN,
    val lastSeenEpochMs: Long? = null,
)

@Serializable
data class TapTriggerAction(
    val type: TapActionType = TapActionType.NONE,
    val value: String = "",
    val label: String = "",
)

fun NfcCard.signatureMatchStrategy(): SignatureMatchStrategy {
    val raw = customFields[CardCustomKeys.KEY_SIG_STRATEGY] ?: return SignatureMatchStrategy.AUTO
    return SignatureMatchStrategy.entries.firstOrNull { it.name == raw } ?: SignatureMatchStrategy.AUTO
}

fun NfcCard.preferredRefillPackage(): String? =
    customFields[CardCustomKeys.KEY_PREFERRED_REFILL]?.takeIf { it.isNotBlank() }

fun NfcCard.assetProfile(): AssetProfile {
    val enabled = customFields[CardCustomKeys.KEY_ASSET_ENABLED]?.equals("true", ignoreCase = true) == true
    val statusRaw = customFields[CardCustomKeys.KEY_ASSET_STATUS]
    val status = AssetStatus.entries.firstOrNull { it.name == statusRaw } ?: AssetStatus.CHECKED_IN
    return AssetProfile(
        enabled = enabled,
        owner = customFields[CardCustomKeys.KEY_ASSET_OWNER].orEmpty(),
        location = customFields[CardCustomKeys.KEY_ASSET_LOCATION].orEmpty(),
        status = status,
        lastSeenEpochMs = customFields[CardCustomKeys.KEY_ASSET_LAST_SEEN]?.toLongOrNull(),
    )
}

fun NfcCard.tapTriggerAction(): TapTriggerAction {
    val rawType = customFields[CardCustomKeys.KEY_TAP_ACTION_TYPE]
    val type = TapActionType.entries.firstOrNull { it.name == rawType } ?: TapActionType.NONE
    return TapTriggerAction(
        type = type,
        value = customFields[CardCustomKeys.KEY_TAP_ACTION_VALUE].orEmpty(),
        label = customFields[CardCustomKeys.KEY_TAP_ACTION_LABEL].orEmpty(),
    )
}

fun Map<String, String>.withSignatureStrategy(strategy: SignatureMatchStrategy): Map<String, String> =
    toMutableMap().apply {
        if (strategy == SignatureMatchStrategy.AUTO) {
            remove(CardCustomKeys.KEY_SIG_STRATEGY)
        } else {
            put(CardCustomKeys.KEY_SIG_STRATEGY, strategy.name)
        }
    }

fun Map<String, String>.withPreferredRefillPackage(packageName: String?): Map<String, String> =
    toMutableMap().apply {
        val clean = packageName?.trim().orEmpty()
        if (clean.isEmpty()) remove(CardCustomKeys.KEY_PREFERRED_REFILL)
        else put(CardCustomKeys.KEY_PREFERRED_REFILL, clean)
    }

fun Map<String, String>.withAssetProfile(profile: AssetProfile): Map<String, String> =
    toMutableMap().apply {
        if (!profile.enabled) {
            remove(CardCustomKeys.KEY_ASSET_ENABLED)
            remove(CardCustomKeys.KEY_ASSET_OWNER)
            remove(CardCustomKeys.KEY_ASSET_LOCATION)
            remove(CardCustomKeys.KEY_ASSET_STATUS)
            remove(CardCustomKeys.KEY_ASSET_LAST_SEEN)
        } else {
            put(CardCustomKeys.KEY_ASSET_ENABLED, "true")
            if (profile.owner.isBlank()) remove(CardCustomKeys.KEY_ASSET_OWNER) else put(CardCustomKeys.KEY_ASSET_OWNER, profile.owner.trim())
            if (profile.location.isBlank()) remove(CardCustomKeys.KEY_ASSET_LOCATION) else put(CardCustomKeys.KEY_ASSET_LOCATION, profile.location.trim())
            put(CardCustomKeys.KEY_ASSET_STATUS, profile.status.name)
            profile.lastSeenEpochMs?.let { put(CardCustomKeys.KEY_ASSET_LAST_SEEN, it.toString()) }
        }
    }

fun Map<String, String>.withAssetLastSeen(epochMs: Long): Map<String, String> =
    toMutableMap().apply {
        put(CardCustomKeys.KEY_ASSET_LAST_SEEN, epochMs.toString())
    }

fun Map<String, String>.withTapTriggerAction(action: TapTriggerAction): Map<String, String> =
    toMutableMap().apply {
        if (action.type == TapActionType.NONE) {
            remove(CardCustomKeys.KEY_TAP_ACTION_TYPE)
            remove(CardCustomKeys.KEY_TAP_ACTION_VALUE)
            remove(CardCustomKeys.KEY_TAP_ACTION_LABEL)
        } else {
            put(CardCustomKeys.KEY_TAP_ACTION_TYPE, action.type.name)
            put(CardCustomKeys.KEY_TAP_ACTION_VALUE, action.value.trim())
            put(CardCustomKeys.KEY_TAP_ACTION_LABEL, action.label.trim())
        }
    }
