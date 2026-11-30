package eu.reluxgroup.landian.core.policy

import eu.reluxgroup.landian.rust.PolicyDiffEntry
import eu.reluxgroup.landian.rust.bridgeConfigDiff
import eu.reluxgroup.landian.rust.bridgeConfigFromPreset
import eu.reluxgroup.landian.rust.bridgeDetectMatchingPreset
import eu.reluxgroup.landian.rust.bridgeVisualState
import kotlinx.serialization.Serializable
import eu.reluxgroup.landian.rust.BridgePolicyConfig as RustBridgePolicyConfig
import eu.reluxgroup.landian.rust.BridgePreset as RustBridgePreset
import eu.reluxgroup.landian.rust.BridgeVisualState as RustBridgeVisualState
import eu.reluxgroup.landian.rust.ContactSyncMode as RustContactSyncMode
import eu.reluxgroup.landian.rust.MirrorDirection as RustMirrorDirection
import eu.reluxgroup.landian.rust.ThemePreference as RustThemePreference

@Serializable
enum class BridgePreset {
    OPEN,
    FILES_ONLY,
    ISOLATED,
    CUSTOM,
    ;

    fun toRust(): RustBridgePreset = when (this) {
        OPEN -> RustBridgePreset.OPEN
        FILES_ONLY -> RustBridgePreset.FILES_ONLY
        ISOLATED -> RustBridgePreset.ISOLATED
        CUSTOM -> RustBridgePreset.CUSTOM
    }

    companion object {
        fun fromRust(rust: RustBridgePreset): BridgePreset = when (rust) {
            RustBridgePreset.OPEN -> OPEN
            RustBridgePreset.FILES_ONLY -> FILES_ONLY
            RustBridgePreset.ISOLATED -> ISOLATED
            RustBridgePreset.CUSTOM -> CUSTOM
        }
    }
}

@Serializable
enum class MirrorDirection {
    OFF,
    PERSONAL_TO_WORK,
    WORK_TO_PERSONAL,
    BOTH,
    ;

    fun toRust(): RustMirrorDirection = when (this) {
        OFF -> RustMirrorDirection.OFF
        PERSONAL_TO_WORK -> RustMirrorDirection.PERSONAL_TO_WORK
        WORK_TO_PERSONAL -> RustMirrorDirection.WORK_TO_PERSONAL
        BOTH -> RustMirrorDirection.BOTH
    }

    companion object {
        fun fromRust(rust: RustMirrorDirection): MirrorDirection = when (rust) {
            RustMirrorDirection.OFF -> OFF
            RustMirrorDirection.PERSONAL_TO_WORK -> PERSONAL_TO_WORK
            RustMirrorDirection.WORK_TO_PERSONAL -> WORK_TO_PERSONAL
            RustMirrorDirection.BOTH -> BOTH
        }
    }
}

@Serializable
enum class ThemePreference {
    DARK,
    LIGHT,
    SYSTEM,
    ;

    fun toRust(): RustThemePreference = when (this) {
        DARK -> RustThemePreference.DARK
        LIGHT -> RustThemePreference.LIGHT
        SYSTEM -> RustThemePreference.SYSTEM
    }

    companion object {
        fun fromRust(rust: RustThemePreference): ThemePreference = when (rust) {
            RustThemePreference.DARK -> DARK
            RustThemePreference.LIGHT -> LIGHT
            RustThemePreference.SYSTEM -> SYSTEM
        }
    }
}

@Serializable
enum class ContactSyncMode {
    OFF,
    ONE_TIME,
    AUTO,
    ;

    fun toRust(): RustContactSyncMode = when (this) {
        OFF -> RustContactSyncMode.OFF
        ONE_TIME -> RustContactSyncMode.ONE_TIME
        AUTO -> RustContactSyncMode.AUTO
    }

    companion object {
        fun fromRust(rust: RustContactSyncMode): ContactSyncMode = when (rust) {
            RustContactSyncMode.OFF -> OFF
            RustContactSyncMode.ONE_TIME -> ONE_TIME
            RustContactSyncMode.AUTO -> AUTO
        }
    }
}

/**
 * Granular cross-profile Bridge policy specification.
 * All policy preset expansion, visual state computation, preset detection, diffing,
 * and Android IntentFilter spec generation execute in Rust (`landian-core`).
 */
@Serializable
data class BridgePolicyConfig(
    val preset: BridgePreset = BridgePreset.OPEN,
    val allowSend: Boolean = true,
    val allowSendMultiple: Boolean = true,
    val allowView: Boolean = true,
    val allowGetContent: Boolean = true,
    val allowOpenDocument: Boolean = true,
    val allowPick: Boolean = true,
    val allowCreateDocument: Boolean = true,
    val allowImageCapture: Boolean = true,
    val allowCrossProfileCopyPaste: Boolean = true,
    val allowContactsSearch: Boolean = true,
    val allowCallerId: Boolean = true,
    val crossProfilePackages: Set<String> = emptySet(),
) {
    fun toRust(): RustBridgePolicyConfig = RustBridgePolicyConfig(
        preset = preset.toRust(),
        allowSend = allowSend,
        allowSendMultiple = allowSendMultiple,
        allowView = allowView,
        allowGetContent = allowGetContent,
        allowOpenDocument = allowOpenDocument,
        allowPick = allowPick,
        allowCreateDocument = allowCreateDocument,
        allowImageCapture = allowImageCapture,
        allowCrossProfileCopyPaste = allowCrossProfileCopyPaste,
        allowContactsSearch = allowContactsSearch,
        allowCallerId = allowCallerId,
        crossProfilePackages = crossProfilePackages.toList(),
    )

    fun visualState(): BridgeVisualState = when (bridgeVisualState(toRust())) {
        RustBridgeVisualState.FLOWING -> BridgeVisualState.FLOWING
        RustBridgeVisualState.DRIPPING -> BridgeVisualState.DRIPPING
        RustBridgeVisualState.SEALED -> BridgeVisualState.SEALED
    }

    fun detectMatchingPreset(): BridgePreset =
        BridgePreset.fromRust(bridgeDetectMatchingPreset(toRust()))

    fun diffWith(other: BridgePolicyConfig): List<PolicyDiffEntry> =
        bridgeConfigDiff(toRust(), other.toRust())

    companion object {
        fun fromRust(rust: RustBridgePolicyConfig): BridgePolicyConfig = BridgePolicyConfig(
            preset = BridgePreset.fromRust(rust.preset),
            allowSend = rust.allowSend,
            allowSendMultiple = rust.allowSendMultiple,
            allowView = rust.allowView,
            allowGetContent = rust.allowGetContent,
            allowOpenDocument = rust.allowOpenDocument,
            allowPick = rust.allowPick,
            allowCreateDocument = rust.allowCreateDocument,
            allowImageCapture = rust.allowImageCapture,
            allowCrossProfileCopyPaste = rust.allowCrossProfileCopyPaste,
            allowContactsSearch = rust.allowContactsSearch,
            allowCallerId = rust.allowCallerId,
            crossProfilePackages = rust.crossProfilePackages.toSet(),
        )

        fun fromPreset(
            preset: BridgePreset,
            existingPackages: Set<String> = emptySet(),
        ): BridgePolicyConfig = fromRust(
            bridgeConfigFromPreset(preset.toRust(), existingPackages.toList()),
        )
    }
}

enum class BridgeVisualState {
    FLOWING,
    DRIPPING,
    SEALED,
}

sealed interface PolicyResult<out T> {
    data class Success<T>(val value: T, val note: String? = null) : PolicyResult<T>
    data class NotProfileOwner(val reason: String) : PolicyResult<Nothing>
    data class OemRestricted(val reason: String, val fallbackUsed: Boolean = false) : PolicyResult<Nothing>
    data class Error(val message: String, val cause: Throwable? = null) : PolicyResult<Nothing>
}
