package eu.reluxgroup.landian

import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import eu.reluxgroup.landian.core.data.LandianSettingsSnapshot
import eu.reluxgroup.landian.core.data.SettingsBackupManager
import eu.reluxgroup.landian.core.oem.OemCompatibilityChecker
import eu.reluxgroup.landian.core.oem.OemVendor
import eu.reluxgroup.landian.core.policy.BridgePolicyConfig
import eu.reluxgroup.landian.core.policy.BridgePreset
import eu.reluxgroup.landian.core.policy.MirrorDirection
import eu.reluxgroup.landian.core.policy.ThemePreference
import eu.reluxgroup.landian.core.policy.WorkScheduleConfig
import eu.reluxgroup.landian.core.policy.WorkScheduleEvaluator
import eu.reluxgroup.landian.core.security.CrossProfileAuth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class WorkScheduleAndBackupTest {

    @Test
    fun workScheduleDaytimeWindowAndWeekendExclusion() {
        val schedule = WorkScheduleConfig(
            enabled = true,
            startHour = 8,
            startMinute = 30,
            endHour = 17,
            endMinute = 30,
            activeDaysIso = setOf(1, 2, 3, 4, 5),
        )
        // Wednesday 10:00 -> active
        assertTrue(WorkScheduleEvaluator.isWithinWorkHours(schedule, LocalDateTime.of(2026, 11, 25, 10, 0)))
        // Wednesday 18:00 -> inactive
        assertFalse(WorkScheduleEvaluator.isWithinWorkHours(schedule, LocalDateTime.of(2026, 11, 25, 18, 0)))
        // Saturday 11:00 -> inactive
        assertFalse(WorkScheduleEvaluator.isWithinWorkHours(schedule, LocalDateTime.of(2026, 11, 28, 11, 0)))
    }

    @Test
    fun workScheduleOvernightShiftAndExemptions() {
        val nightShift = WorkScheduleConfig(
            enabled = true,
            startHour = 22,
            startMinute = 0,
            endHour = 6,
            endMinute = 0,
            activeDaysIso = setOf(1, 2, 3, 4, 5),
            exemptPackages = setOf("org.thoughtcrime.securesms"),
        )
        // Monday 23:15 -> active
        assertTrue(WorkScheduleEvaluator.isWithinWorkHours(nightShift, LocalDateTime.of(2026, 11, 23, 23, 15)))
        // Tuesday 03:30 (from Monday night shift) -> active
        assertTrue(WorkScheduleEvaluator.isWithinWorkHours(nightShift, LocalDateTime.of(2026, 11, 24, 3, 30)))
        // Tuesday 12:00 -> inactive
        assertFalse(WorkScheduleEvaluator.isWithinWorkHours(nightShift, LocalDateTime.of(2026, 11, 24, 12, 0)))

        val toFreeze = WorkScheduleEvaluator.packagesToFreezeOutsideHours(
            installedWorkPackages = listOf("com.whatsapp", "org.thoughtcrime.securesms", "eu.reluxgroup.landian"),
            exemptPackages = nightShift.exemptPackages,
            selfPackageName = "eu.reluxgroup.landian",
        )
        assertEquals(listOf("com.whatsapp"), toFreeze)
    }

    @Test
    fun jsonSettingsBackupRoundTripPreservesAllFields() {
        val original = LandianSettingsSnapshot(
            theme = ThemePreference.LIGHT,
            dynamicColor = true,
            languageTag = "sq",
            bridgePolicy = BridgePolicyConfig.fromPreset(BridgePreset.FILES_ONLY, setOf("com.whatsapp")),
            mirrorScreenshots = MirrorDirection.PERSONAL_TO_WORK,
            mirrorCamera = MirrorDirection.BOTH,
            clipboardSyncEnabled = true,
            clipboardTextOnly = true,
            biometricAppLock = true,
            customAppLabels = mapOf("com.whatsapp" to "WhatsApp Arbeit"),
        )
        val encoded = SettingsBackupManager.exportSettingsJson(original)
        val decoded = SettingsBackupManager.importSettingsJson(encoded).getOrThrow()
        assertEquals(original, decoded)
    }

    @Test
    fun shelterMigrationManifestRoundTripSortsAndDeduplicates() {
        val json = SettingsBackupManager.exportMigrationJson(
            listOf("org.telegram.messenger", "com.whatsapp", "com.whatsapp"),
            nowMs = 1_700_000_000_000L,
        )
        val manifest = SettingsBackupManager.importMigrationJson(json).getOrThrow()
        assertEquals(listOf("com.whatsapp", "org.telegram.messenger"), manifest.packages)
    }

    @Test
    fun oemVendorDetectionIdentifiesMajorManufacturers() {
        assertEquals(OemVendor.SAMSUNG, OemCompatibilityChecker.detectVendor("samsung", "samsung", "UP1A", "samsung/a"))
        assertEquals(OemVendor.XIAOMI_HYPEROS, OemCompatibilityChecker.detectVendor("Xiaomi", "Redmi", "OS2.0", "redmi/b"))
        assertEquals(OemVendor.HUAWEI, OemCompatibilityChecker.detectVendor("HUAWEI", "HUAWEI", "EMUI", "huawei/c"))
        assertEquals(OemVendor.GRAPHENE_OS, OemCompatibilityChecker.detectVendor("Google", "google", "GrapheneOS 2026", "graphene/d"))
        assertEquals(OemVendor.PIXEL_AOSP, OemCompatibilityChecker.detectVendor("Google", "google", "AP4A", "google/pixel"))
    }

    @Test
    fun crossProfileAuthEnforcesProvisioningPairingZeroTofuExtrasIntegrityAndReplayCache() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        CrossProfileAuth.resetKey(ctx)

        // 1) Zero TOFU: signing & verifying MUST fail when unpaired!
        val unpaired = Intent("eu.reluxgroup.landian.action.START_SERVICE")
        assertFalse(CrossProfileAuth.signIntent(ctx, unpaired))
        assertFalse(CrossProfileAuth.verifyIntent(ctx, unpaired))

        // 2) Provisioning handover via EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE
        val adminExtras = CrossProfileAuth.prepareProvisioningAdminExtras(ctx)
        assertTrue(adminExtras.containsKey(CrossProfileAuth.EXTRA_PROVISIONING_IPC_KEY))

        // Simulate Work profile consuming the provisioning extras bundle
        val provisionIntent = Intent(android.app.admin.DevicePolicyManager.ACTION_PROVISION_MANAGED_PROFILE).apply {
            putExtra(android.app.admin.DevicePolicyManager.EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE, adminExtras)
        }
        CrossProfileAuth.resetKey(ctx)
        assertTrue(CrossProfileAuth.consumeProvisioningAdminExtras(ctx, provisionIntent))
        assertTrue(CrossProfileAuth.isPaired(ctx))

        // 3) Sign Intent with action + extras + timestamp + nonce
        val signed = Intent("eu.reluxgroup.landian.action.UNFREEZE_AND_LAUNCH").apply {
            putExtra("packageName", "com.whatsapp")
            putExtra("shouldFreeze", true)
        }
        assertTrue(CrossProfileAuth.signIntent(ctx, signed))
        assertTrue(signed.hasExtra(CrossProfileAuth.EXTRA_NONCE))
        assertEquals(
            eu.reluxgroup.landian.rust.IpcVerifyOutcome.VALID,
            CrossProfileAuth.verifyIntentDetailed(ctx, signed),
        )

        // 4) Replaying exact same signed Intent (same nonce) MUST be rejected!
        assertEquals(
            eu.reluxgroup.landian.rust.IpcVerifyOutcome.REPLAY_DETECTED,
            CrossProfileAuth.verifyIntentDetailed(ctx, signed),
        )

        // 5) Tampering with an extra MUST invalidate HMAC!
        val tampered = Intent("eu.reluxgroup.landian.action.UNFREEZE_AND_LAUNCH").apply {
            putExtra("packageName", "com.whatsapp")
        }
        assertTrue(CrossProfileAuth.signIntent(ctx, tampered))
        tampered.putExtra("packageName", "com.evil.attacker")
        assertEquals(
            eu.reluxgroup.landian.rust.IpcVerifyOutcome.INVALID_SIGNATURE,
            CrossProfileAuth.verifyIntentDetailed(ctx, tampered),
        )
    }

    @Test
    fun rustCoreTransferFolderSyncContactsAndSqliteWorkEndToEndViaUniFfi() {
        val tempDir = java.nio.file.Files.createTempDirectory("landian_rust_test").toFile()
        try {
            // 1) Chunked copy + BLAKE3 checksum via Rust
            val src = java.io.File(tempDir, "sample.bin")
            val dst = java.io.File(tempDir, "copied.bin")
            val payload = ByteArray(128 * 1024) { (it % 251).toByte() }
            src.writeBytes(payload)

            val transfer = eu.reluxgroup.landian.rust.copyFileChunkedResumable(
                sourcePath = src.absolutePath,
                destPath = dst.absolutePath,
                chunkSizeBytes = 32u * 1024u,
                verifySourceChecksum = true,
                callback = null,
            )
            assertTrue(transfer.completed)
            assertEquals(payload.size.toULong(), transfer.bytesCopied)
            assertEquals(
                eu.reluxgroup.landian.rust.computeBytesBlake3(payload),
                transfer.blake3Hex,
            )

            // 2) Folder sync 3-way diff via Rust
            val plan = eu.reluxgroup.landian.rust.computeFolderSyncPlan(
                personalEntries = listOf(
                    eu.reluxgroup.landian.rust.SyncFileEntry("doc.pdf", 100uL, 10_000L, "h1"),
                ),
                workEntries = emptyList(),
                lastSyncedBaseline = emptyList(),
                conflictPolicy = eu.reluxgroup.landian.rust.ConflictPolicy.NEWEST_WINS,
            )
            assertEquals(1, plan.size)
            assertEquals(eu.reluxgroup.landian.rust.SyncActionKind.COPY_PERSONAL_TO_WORK, plan.first().action)

            // 3) vCard parse + diff via Rust
            val parsed = eu.reluxgroup.landian.rust.parseVcards(
                "BEGIN:VCARD\r\nVERSION:3.0\r\nUID:u1\r\nFN:Max Mustermann\r\nTEL;TYPE=CELL:+49 170 5551234\r\nCATEGORIES:Kunden\r\nEND:VCARD\r\n",
            )
            assertEquals(1, parsed.size)
            assertEquals("+491705551234", parsed.first().phones.first().normalized)
            val diff = eu.reluxgroup.landian.rust.computeContactsDiff(parsed, emptyList(), listOf("Kunden"))
            assertEquals(1, diff.toInsert.size)

            // 4) rusqlite LandianStore via Rust
            val store = eu.reluxgroup.landian.rust.LandianStore.open(java.io.File(tempDir, "test.db").absolutePath)
            store.appendEventLog(1000L, "INFO", "UnitTest", "Rust SQLite live", "")
            assertTrue(store.exportEventLogsText(10u).contains("Rust SQLite live"))
            store.close()
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
