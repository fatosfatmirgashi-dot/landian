package eu.reluxgroup.landian

import android.content.Intent
import android.provider.MediaStore
import androidx.test.core.app.ApplicationProvider
import eu.reluxgroup.landian.core.policy.BridgePolicyConfig
import eu.reluxgroup.landian.core.policy.BridgePolicyManager
import eu.reluxgroup.landian.core.policy.BridgePreset
import eu.reluxgroup.landian.core.policy.BridgeVisualState
import eu.reluxgroup.landian.core.policy.PolicyResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class BridgePolicyLogicTest {

    @Test
    fun presetOpenEnablesAllBidirectionalRulesAndFlowingState() {
        val cfg = BridgePolicyConfig.fromPreset(BridgePreset.OPEN)
        assertEquals(BridgePreset.OPEN, cfg.detectMatchingPreset())
        assertEquals(BridgeVisualState.FLOWING, cfg.visualState())
        assertTrue(cfg.allowSend)
        assertTrue(cfg.allowSendMultiple)
        assertTrue(cfg.allowView)
        assertTrue(cfg.allowGetContent)
        assertTrue(cfg.allowOpenDocument)
        assertTrue(cfg.allowPick)
        assertTrue(cfg.allowCreateDocument)
        assertTrue(cfg.allowImageCapture)
        assertTrue(cfg.allowCrossProfileCopyPaste)
        assertTrue(cfg.allowContactsSearch)
        assertTrue(cfg.allowCallerId)
    }

    @Test
    fun presetFilesOnlyYieldsDrippingVisualState() {
        val cfg = BridgePolicyConfig.fromPreset(BridgePreset.FILES_ONLY)
        assertEquals(BridgePreset.FILES_ONLY, cfg.detectMatchingPreset())
        assertEquals(BridgeVisualState.DRIPPING, cfg.visualState())
        assertTrue(cfg.allowSend)
        assertTrue(cfg.allowOpenDocument)
        assertFalse(cfg.allowCrossProfileCopyPaste)
        assertFalse(cfg.allowContactsSearch)
        assertFalse(cfg.allowImageCapture)
    }

    @Test
    fun presetIsolatedDisablesAllRulesAndYieldsSealedState() {
        val cfg = BridgePolicyConfig.fromPreset(BridgePreset.ISOLATED)
        assertEquals(BridgePreset.ISOLATED, cfg.detectMatchingPreset())
        assertEquals(BridgeVisualState.SEALED, cfg.visualState())
        assertFalse(cfg.allowSend)
        assertFalse(cfg.allowCrossProfileCopyPaste)
    }

    @Test
    fun customRuleCombinationDetectsCustomPreset() {
        val cfg = BridgePolicyConfig.fromPreset(BridgePreset.ISOLATED).copy(allowImageCapture = true)
        assertEquals(BridgePreset.CUSTOM, cfg.detectMatchingPreset())
        assertEquals(BridgeVisualState.DRIPPING, cfg.visualState())
    }

    @Test
    fun buildBridgeIntentFiltersIncludesAllRequiredActionsWhenOpen() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val manager = BridgePolicyManager(context)
        val filters = manager.buildBridgeIntentFilters(BridgePolicyConfig.fromPreset(BridgePreset.OPEN))
        val actions = filters.flatMap { f -> (0 until f.countActions()).map { f.getAction(it) } }.toSet()

        assertTrue(Intent.ACTION_SEND in actions)
        assertTrue(Intent.ACTION_SEND_MULTIPLE in actions)
        assertTrue(Intent.ACTION_VIEW in actions)
        assertTrue(Intent.ACTION_GET_CONTENT in actions)
        assertTrue(Intent.ACTION_OPEN_DOCUMENT in actions)
        assertTrue(Intent.ACTION_PICK in actions)
        assertTrue(Intent.ACTION_CREATE_DOCUMENT in actions)
        assertTrue(MediaStore.ACTION_IMAGE_CAPTURE in actions)
    }

    @Test
    fun rustBridgeConfigDiffDetectsPolicyChanges() {
        val open = BridgePolicyConfig.fromPreset(BridgePreset.OPEN, setOf("com.whatsapp"))
        val modified = open.copy(allowOpenDocument = false, allowCrossProfileCopyPaste = false)
        val diff = open.diffWith(modified)
        assertEquals(2, diff.size)
        assertTrue(diff.any { it.field == "allow_open_document" && it.newValue == "false" })
        assertTrue(diff.any { it.field == "allow_cross_profile_copy_paste" && it.newValue == "false" })
    }

    @Test
    fun buildBridgeIntentFiltersEmptyWhenIsolated() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val manager = BridgePolicyManager(context)
        val filters = manager.buildBridgeIntentFilters(BridgePolicyConfig.fromPreset(BridgePreset.ISOLATED))
        assertTrue(filters.isEmpty())
    }

    @Test
    fun applyBridgePoliciesReturnsNotProfileOwnerWithoutCrashing() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val manager = BridgePolicyManager(context)
        val result = manager.applyBridgePolicies(BridgePolicyConfig.fromPreset(BridgePreset.OPEN))
        assertTrue(result is PolicyResult.NotProfileOwner)
    }

    @Test
    fun crossProfileSelfTestProbesAllRequiredPickerAndShareCombinations() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val manager = BridgePolicyManager(context)
        val probes = manager.runCrossProfileSelfTest("Privat")
        assertEquals(6, probes.size)
        assertTrue(probes.any { it.action == "GET_CONTENT" && it.mimeType == "image/*" && it.openable })
        assertTrue(probes.any { it.action == "GET_CONTENT" && it.mimeType == "*/*" && it.openable })
        assertTrue(probes.any { it.action == "OPEN_DOCUMENT" && it.mimeType == "image/*" && it.openable })
        assertTrue(probes.any { it.action == "OPEN_DOCUMENT" && it.mimeType == "*/*" && it.openable })
        assertTrue(probes.any { it.action == "SEND" && it.mimeType == "image/*" && !it.openable })
        assertTrue(probes.any { it.action == "SEND" && it.mimeType == "*/*" && !it.openable })
    }
}
