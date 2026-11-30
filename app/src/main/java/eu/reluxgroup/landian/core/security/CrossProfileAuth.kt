package eu.reluxgroup.landian.core.security

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PersistableBundle
import android.security.keystore.KeyProperties
import android.security.keystore.KeyProtection
import eu.reluxgroup.landian.core.crash.LocalCrashLogger
import eu.reluxgroup.landian.rust.IpcAuthVerifier
import eu.reluxgroup.landian.rust.IpcExtraEntry
import eu.reluxgroup.landian.rust.IpcVerifyOutcome
import eu.reluxgroup.landian.rust.buildIpcCanonicalPayload
import eu.reluxgroup.landian.rust.computeBytesBlake3
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

/**
 * Zero-TOFU, Android-Keystore-backed IPC authentication for cross-profile intents.
 *
 * Security model:
 * 1. Pairing key (256-bit) is generated in Personal and handed exclusively into Work via
 *    `DevicePolicyManager.EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE` during Managed Profile provisioning
 *    (or explicitly rotated via user-confirmed two-profile Re-Pairing dialog).
 * 2. Secret key material is imported into Android Keystore (`HmacSHA256`, non-exportable) — never
 *    stored in plaintext SharedPreferences on real Android devices.
 * 3. Every signed Intent binds: action + all non-binder extras + timestamp + random 128-bit nonce.
 * 4. Rust (`IpcAuthVerifier`) performs canonical serialization, constant-time MAC check, timestamp
 *    window enforcement, and thread-safe Nonce Replay Cache protection.
 */
object CrossProfileAuth {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEYSTORE_ALIAS = "landian_ipc_hmac_v2"
    private const val LEGACY_PREFS_NAME = "landian_cross_profile_auth"

    const val EXTRA_PROVISIONING_IPC_KEY = "eu.reluxgroup.landian.provisioning.IPC_KEY_HEX"
    const val EXTRA_TIMESTAMP = "landian_ts"
    const val EXTRA_NONCE = "landian_nonce"
    const val EXTRA_SIGNATURE = "landian_sig"

    private val EXCLUDED_EXTRA_KEYS = setOf(
        EXTRA_TIMESTAMP,
        EXTRA_NONCE,
        EXTRA_SIGNATURE,
        "landian_same_process",
        "extra",
        "callback",
    )

    private val secureRandom = SecureRandom()
    private val rustVerifier = IpcAuthVerifier()

    // Fallback strictly for host JVM / Robolectric unit tests where AndroidKeyStore provider is absent.
    @Volatile
    private var jvmTestKeyFallback: SecretKey? = null

    fun isPaired(context: Context): Boolean {
        clearLegacyPlaintextPrefs(context)
        return loadKeystoreSecretKey() != null
    }

    /**
     * Generates a fresh 256-bit secret key, imports it into Personal's Android Keystore,
     * and returns a PersistableBundle for `EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE`.
     */
    fun prepareProvisioningAdminExtras(context: Context): PersistableBundle {
        clearLegacyPlaintextPrefs(context)
        val rawKey = generateRandomKeyBytes()
        importKeyBytes(context, rawKey)
        return PersistableBundle().apply {
            putString(EXTRA_PROVISIONING_IPC_KEY, rawKey.toHexString())
        }
    }

    /**
     * Imports the 256-bit provisioning key passed from Personal inside
     * `DevicePolicyManager.EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE` into Work's Android Keystore.
     */
    fun consumeProvisioningAdminExtras(context: Context, intent: Intent?): Boolean {
        clearLegacyPlaintextPrefs(context)
        if (intent == null) return false
        val extrasBundle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(
                DevicePolicyManager.EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE,
                PersistableBundle::class.java,
            )
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(DevicePolicyManager.EXTRA_PROVISIONING_ADMIN_EXTRAS_BUNDLE)
        } ?: return false

        val hexKey = extrasBundle.getString(EXTRA_PROVISIONING_IPC_KEY) ?: return false
        return importHexKey(context, hexKey)
    }

    /**
     * Generates a candidate 256-bit key + deterministic 6-digit confirmation code for confirmed
     * two-profile Re-Pairing ("Neu koppeln"). Does NOT modify Keystore until both profiles confirm.
     */
    fun generatePendingRepairCandidate(): Pair<String, String> {
        val raw = generateRandomKeyBytes()
        val hex = raw.toHexString()
        val code = computeVerificationCode(raw)
        return hex to code
    }

    fun computeVerificationCodeFromHex(hexKey: String): String {
        val bytes = runCatching { hexKey.hexToBytes() }.getOrNull() ?: return "000 000"
        return computeVerificationCode(bytes)
    }

    private fun computeVerificationCode(rawKey: ByteArray): String {
        val hashHex = computeBytesBlake3(rawKey)
        val num = hashHex.take(8).toLong(16) % 1_000_000L
        val padded = num.toString().padStart(6, '0')
        return "${padded.substring(0, 3)} ${padded.substring(3, 6)}"
    }

    fun importHexKey(context: Context, hexKey: String): Boolean {
        clearLegacyPlaintextPrefs(context)
        if (hexKey.length != 64) return false
        val bytes = runCatching { hexKey.hexToBytes() }.getOrNull() ?: return false
        if (bytes.size != 32) return false
        importKeyBytes(context, bytes)
        rustVerifier.clearNonces()
        return true
    }

    /**
     * Signs an Intent over action + all relevant extras + timestamp + random 128-bit nonce.
     * Returns false if not yet paired (ZERO Trust-on-First-Use!).
     */
    fun signIntent(context: Context, intent: Intent): Boolean {
        clearLegacyPlaintextPrefs(context)
        val secretKey = loadKeystoreSecretKey() ?: return false
        val action = intent.action.orEmpty()
        if (action.isBlank()) return false

        val now = System.currentTimeMillis()
        val nonceBytes = ByteArray(16).also { secureRandom.nextBytes(it) }
        val nonce = nonceBytes.toHexString()
        val extras = extractCanonicalExtras(intent)
        val canonicalPayload = buildIpcCanonicalPayload(action, extras, now, nonce)
        val sigHex = computeMacWithKey(secretKey, canonicalPayload)

        intent.putExtra(EXTRA_TIMESTAMP, now)
        intent.putExtra(EXTRA_NONCE, nonce)
        intent.putExtra(EXTRA_SIGNATURE, sigHex)
        return true
    }

    fun verifyIntent(context: Context, intent: Intent): Boolean =
        verifyIntentDetailed(context, intent) == IpcVerifyOutcome.VALID

    fun verifyIntentDetailed(context: Context, intent: Intent): IpcVerifyOutcome {
        clearLegacyPlaintextPrefs(context)
        val secretKey = loadKeystoreSecretKey() ?: return IpcVerifyOutcome.INVALID_SIGNATURE
        val action = intent.action.orEmpty()
        if (action.isBlank()) return IpcVerifyOutcome.MALFORMED_INPUT

        val ts = intent.getLongExtra(EXTRA_TIMESTAMP, 0L)
        val nonce = intent.getStringExtra(EXTRA_NONCE) ?: return IpcVerifyOutcome.MALFORMED_INPUT
        val providedSig = intent.getStringExtra(EXTRA_SIGNATURE) ?: return IpcVerifyOutcome.MALFORMED_INPUT
        val extras = extractCanonicalExtras(intent)

        val canonicalPayload = buildIpcCanonicalPayload(action, extras, ts, nonce)
        val expectedSig = computeMacWithKey(secretKey, canonicalPayload)
        val outcome = rustVerifier.verifyKeystoreMac(
            timestampMs = ts,
            nonce = nonce,
            providedSigHex = providedSig,
            expectedSigHex = expectedSig,
            nowMs = System.currentTimeMillis(),
        )
        if (outcome != IpcVerifyOutcome.VALID) {
            LocalCrashLogger.recordWarning(
                context,
                "CrossProfileAuth",
                "Rejected IPC intent '$action': $outcome",
            )
        }
        return outcome
    }

    fun resetKey(context: Context) {
        clearLegacyPlaintextPrefs(context)
        jvmTestKeyFallback = null
        rustVerifier.clearNonces()
        runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (ks.containsAlias(KEYSTORE_ALIAS)) {
                ks.deleteEntry(KEYSTORE_ALIAS)
            }
        }
    }

    internal fun extractCanonicalExtras(intent: Intent): List<IpcExtraEntry> {
        val bundle = intent.extras ?: return emptyList()
        val entries = mutableListOf<IpcExtraEntry>()
        for (key in bundle.keySet().sorted()) {
            if (key in EXCLUDED_EXTRA_KEYS) continue
            @Suppress("DEPRECATION")
            val value = bundle.get(key) ?: continue
            val serialized = when (value) {
                is String -> value
                is Boolean, is Int, is Long, is Short, is Byte, is Float, is Double -> value.toString()
                is Array<*> -> value.joinToString(separator = "\u001F") { it?.toString().orEmpty() }
                is Collection<*> -> value.joinToString(separator = "\u001F") { it?.toString().orEmpty() }
                is android.net.Uri -> value.toString()
                else -> continue // Ignore non-serializable Binders/nested Bundles
            }
            entries.add(IpcExtraEntry(key = key, value = serialized))
        }
        return entries
    }

    private fun generateRandomKeyBytes(): ByteArray =
        ByteArray(32).also { secureRandom.nextBytes(it) }

    private fun importKeyBytes(context: Context, keyBytes: ByteArray) {
        val secretKey = SecretKeySpec(keyBytes, KeyProperties.KEY_ALGORITHM_HMAC_SHA256)
        val storedInKeystore = runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val protection = KeyProtection.Builder(
                KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY,
            )
                .setDigests(KeyProperties.DIGEST_SHA256)
                .build()
            ks.setEntry(KEYSTORE_ALIAS, KeyStore.SecretKeyEntry(secretKey), protection)
            true
        }.getOrElse { err ->
            // Only use in-memory fallback on JVM unit tests (Robolectric lacks AndroidKeyStore provider)
            if (Build.FINGERPRINT.equals("robolectric", ignoreCase = true) ||
                System.getProperty("java.vm.name").orEmpty().contains("OpenJDK", ignoreCase = true)
            ) {
                jvmTestKeyFallback = secretKey
                false
            } else {
                LocalCrashLogger.recordException(context, "CrossProfileAuth.keystoreImport", err)
                throw err
            }
        }
        if (storedInKeystore) {
            jvmTestKeyFallback = null
        }
    }

    private fun loadKeystoreSecretKey(): SecretKey? {
        val ksKey = runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            (ks.getEntry(KEYSTORE_ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
        }.getOrNull()
        return ksKey ?: jvmTestKeyFallback
    }

    private fun computeMacWithKey(key: SecretKey, payload: ByteArray): String {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(key)
        return mac.doFinal(payload).toHexString()
    }

    private fun clearLegacyPlaintextPrefs(context: Context) {
        runCatching {
            val legacy = context.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
            if (legacy.contains("hmac_key_hex")) {
                legacy.edit().clear().apply()
            }
        }
    }

    private fun ByteArray.toHexString(): String =
        joinToString(separator = "") { "%02X".format(it) }

    private fun String.hexToBytes(): ByteArray {
        val out = ByteArray(length / 2)
        for (i in out.indices) {
            out[i] = substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
        return out
    }
}
