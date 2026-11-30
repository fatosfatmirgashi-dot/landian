package eu.reluxgroup.landian.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import eu.reluxgroup.landian.R
import eu.reluxgroup.landian.core.crash.LocalCrashLogger
import eu.reluxgroup.landian.core.data.LandianPreferences
import eu.reluxgroup.landian.core.policy.BridgePolicyManager
import eu.reluxgroup.landian.core.security.CrossProfileAuth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Work-profile confirmation dialog for explicit two-profile IPC Re-Pairing ("Neu koppeln").
 * Never replaces the Android Keystore IPC secret without explicit user approval in BOTH profiles
 * showing the matching 6-digit BLAKE3 verification code.
 */
class ConfirmRepairActivity : Activity() {

    companion object {
        const val ACTION_REQUEST_REPAIR = "eu.reluxgroup.landian.action.REQUEST_REPAIR"
        const val EXTRA_CANDIDATE_KEY_HEX = "repair_candidate_key_hex"
        const val EXTRA_VERIFICATION_CODE = "repair_verification_code"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val candidateHex = intent?.getStringExtra(EXTRA_CANDIDATE_KEY_HEX).orEmpty()
        val providedCode = intent?.getStringExtra(EXTRA_VERIFICATION_CODE).orEmpty()
        val computedCode = CrossProfileAuth.computeVerificationCodeFromHex(candidateHex)
        val policyManager = BridgePolicyManager(applicationContext)

        if (candidateHex.length != 64 || providedCode != computedCode || !policyManager.isProfileOwner()) {
            setResult(RESULT_CANCELED)
            finish()
            return
        }

        AlertDialog.Builder(this)
            .setTitle(R.string.ipc_repair_work_dialog_title)
            .setMessage(getString(R.string.ipc_repair_work_dialog_body, computedCode))
            .setCancelable(true)
            .setNegativeButton(R.string.common_cancel) { _, _ ->
                setResult(RESULT_CANCELED)
                finish()
            }
            .setPositiveButton(R.string.ipc_repair_confirm_button) { _, _ ->
                val ok = CrossProfileAuth.importHexKey(applicationContext, candidateHex)
                if (ok) {
                    LocalCrashLogger.recordInfo(
                        applicationContext,
                        "CrossProfileAuth",
                        "Confirmed IPC re-pairing in Work profile (code $computedCode)",
                    )
                    CoroutineScope(Dispatchers.IO).launch {
                        runCatching { LandianPreferences(applicationContext).setIpcPaired(true) }
                    }
                    setResult(
                        RESULT_OK,
                        Intent().putExtra(EXTRA_VERIFICATION_CODE, computedCode),
                    )
                } else {
                    setResult(RESULT_CANCELED)
                }
                finish()
            }
            .setOnCancelListener {
                setResult(RESULT_CANCELED)
                finish()
            }
            .show()
    }
}
