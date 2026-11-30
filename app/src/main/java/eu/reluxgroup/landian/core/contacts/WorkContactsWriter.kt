package eu.reluxgroup.landian.core.contacts

import android.Manifest
import android.accounts.Account
import android.accounts.AccountManager
import android.app.admin.DevicePolicyManager
import android.content.ContentProviderOperation
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import eu.reluxgroup.landian.core.crash.LocalCrashLogger
import eu.reluxgroup.landian.core.policy.BridgePolicyManager
import eu.reluxgroup.landian.rust.ContactRecord
import eu.reluxgroup.landian.rust.computeContactsDiff
import eu.reluxgroup.landian.service.contacts.LandianAccountAuthenticatorService
import kotlinx.serialization.Serializable

@Serializable
data class ContactSyncSummary(
    val inserted: Int = 0,
    val updated: Int = 0,
    val deleted: Int = 0,
    val unchanged: Int = 0,
    val error: String = "",
)

/**
 * Runs inside the Work profile: ensures the local "Landian" account exists and is visible in
 * Contacts & WhatsApp (`UNGROUPED_VISIBLE = 1`), computes the exact insert/update/delete mirror
 * diff in Rust (`computeContactsDiff`), and writes changes atomically via SyncAdapter URIs.
 */
object WorkContactsWriter {

    private const val ACCOUNT_NAME = LandianAccountAuthenticatorService.ACCOUNT_NAME
    private const val ACCOUNT_TYPE = LandianAccountAuthenticatorService.ACCOUNT_TYPE
    private const val BATCH_SIZE = 30

    private fun syncAdapterUri(uri: Uri): Uri = uri.buildUpon()
        .appendQueryParameter(ContactsContract.CALLER_IS_SYNCADAPTER, "true")
        .appendQueryParameter(ContactsContract.RawContacts.ACCOUNT_NAME, ACCOUNT_NAME)
        .appendQueryParameter(ContactsContract.RawContacts.ACCOUNT_TYPE, ACCOUNT_TYPE)
        .build()

    fun ensurePermissionsAndAccount(context: Context): Boolean {
        val policyManager = BridgePolicyManager(context)
        if (policyManager.isProfileOwner()) {
            val dpm = context.getSystemService(DevicePolicyManager::class.java)
            if (dpm != null) {
                runCatching {
                    dpm.setPermissionGrantState(
                        policyManager.adminComponent,
                        context.packageName,
                        Manifest.permission.READ_CONTACTS,
                        DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED,
                    )
                    dpm.setPermissionGrantState(
                        policyManager.adminComponent,
                        context.packageName,
                        Manifest.permission.WRITE_CONTACTS,
                        DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED,
                    )
                }
            }
        }

        val hasWrite = ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CONTACTS) ==
            PackageManager.PERMISSION_GRANTED
        if (!hasWrite) return false

        val am = AccountManager.get(context)
        val account = Account(ACCOUNT_NAME, ACCOUNT_TYPE)
        val existing = runCatching { am.getAccountsByType(ACCOUNT_TYPE) }.getOrDefault(emptyArray())
        if (existing.none { it.name == ACCOUNT_NAME }) {
            runCatching {
                am.addAccountExplicitly(account, null, Bundle.EMPTY)
                ContentResolver.setIsSyncable(account, ContactsContract.AUTHORITY, 1)
                ContentResolver.setSyncAutomatically(account, ContactsContract.AUTHORITY, false)
            }.onFailure { err ->
                LocalCrashLogger.recordException(context, "WorkContactsWriter.addAccount", err)
            }
        }

        // Ensure contacts under the local "Landian" account are visible in Contacts & WhatsApp!
        runCatching {
            val values = ContentValues().apply {
                put(ContactsContract.Settings.ACCOUNT_NAME, ACCOUNT_NAME)
                put(ContactsContract.Settings.ACCOUNT_TYPE, ACCOUNT_TYPE)
                put(ContactsContract.Settings.UNGROUPED_VISIBLE, 1)
                put(ContactsContract.Settings.SHOULD_SYNC, 1)
            }
            context.contentResolver.insert(syncAdapterUri(ContactsContract.Settings.CONTENT_URI), values)
        }.onFailure { err ->
            LocalCrashLogger.recordWarning(context, "WorkContactsWriter.settings", err.message ?: "Settings update skipped")
        }

        return true
    }

    fun applyPersonalContactsMirror(
        context: Context,
        personalContacts: List<ContactRecord>,
        allowedLabels: List<String>,
    ): ContactSyncSummary {
        if (!ensurePermissionsAndAccount(context)) {
            return ContactSyncSummary(error = "WRITE_CONTACTS permission unavailable in Work profile")
        }

        val cr = context.contentResolver
        val existingRawIdByStableId = linkedMapOf<String, Long>()
        val duplicateRawIdsToCleanup = mutableListOf<Long>()
        val existingRecords = mutableListOf<ContactRecord>()

        runCatching {
            cr.query(
                syncAdapterUri(ContactsContract.RawContacts.CONTENT_URI),
                arrayOf(
                    ContactsContract.RawContacts._ID,
                    ContactsContract.RawContacts.SOURCE_ID,
                    ContactsContract.RawContacts.SYNC1,
                    ContactsContract.RawContacts.SYNC2,
                ),
                "${ContactsContract.RawContacts.ACCOUNT_NAME} = ? AND ${ContactsContract.RawContacts.ACCOUNT_TYPE} = ? AND ${ContactsContract.RawContacts.DELETED} = 0",
                arrayOf(ACCOUNT_NAME, ACCOUNT_TYPE),
                null,
            )?.use { c ->
                val idIdx = c.getColumnIndex(ContactsContract.RawContacts._ID)
                val srcIdx = c.getColumnIndex(ContactsContract.RawContacts.SOURCE_ID)
                val s1Idx = c.getColumnIndex(ContactsContract.RawContacts.SYNC1)
                val s2Idx = c.getColumnIndex(ContactsContract.RawContacts.SYNC2)
                while (c.moveToNext()) {
                    val rawId = c.getLong(idIdx)
                    val stableId = c.getString(s1Idx)?.takeIf { it.isNotBlank() }
                        ?: c.getString(srcIdx).orEmpty()
                    val hash = c.getString(s2Idx).orEmpty()
                    if (stableId.isNotBlank()) {
                        if (existingRawIdByStableId.containsKey(stableId)) {
                            duplicateRawIdsToCleanup.add(rawId)
                        } else {
                            existingRawIdByStableId[stableId] = rawId
                            existingRecords.add(
                                ContactRecord(
                                    stableId = stableId,
                                    sourceKey = stableId,
                                    displayName = "",
                                    givenName = "",
                                    familyName = "",
                                    organization = "",
                                    phones = emptyList(),
                                    emails = emptyList(),
                                    labels = emptyList(),
                                    notes = "",
                                    contentHash = hash,
                                ),
                            )
                        }
                    }
                }
            }
        }

        val storedHashByStableId = existingRecords.associate { it.stableId to it.contentHash }
        val rustDiff = computeContactsDiff(
            personalContacts = personalContacts,
            existingWorkContacts = existingRecords,
            allowedLabels = allowedLabels,
        )

        val toInsert = rustDiff.toInsert
        val toUpdate = mutableListOf<ContactRecord>()
        var unchanged = rustDiff.unchangedCount.toInt()
        for (candidate in rustDiff.toUpdate) {
            val stored = storedHashByStableId[candidate.stableId]
            if (stored != null && stored == candidate.contentHash) {
                unchanged++
            } else {
                toUpdate.add(candidate)
            }
        }
        val toDelete = rustDiff.toDeleteStableIds

        return try {
            // Apply inserts in batches
            toInsert.chunked(BATCH_SIZE).forEach { chunk ->
                val ops = ArrayList<ContentProviderOperation>()
                for (contact in chunk) {
                    val rawIdx = ops.size
                    ops.add(
                        ContentProviderOperation.newInsert(syncAdapterUri(ContactsContract.RawContacts.CONTENT_URI))
                            .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, ACCOUNT_NAME)
                            .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, ACCOUNT_TYPE)
                            .withValue(ContactsContract.RawContacts.SOURCE_ID, contact.stableId)
                            .withValue(ContactsContract.RawContacts.SYNC1, contact.stableId)
                            .withValue(ContactsContract.RawContacts.SYNC2, contact.contentHash)
                            .withValue(ContactsContract.RawContacts.DIRTY, 0)
                            .build(),
                    )
                    appendContactDataOps(ops, contact, rawContactBackRef = rawIdx, rawContactId = null)
                }
                if (ops.isNotEmpty()) {
                    cr.applyBatch(ContactsContract.AUTHORITY, ops)
                }
            }

            // Apply updates in batches
            toUpdate.chunked(BATCH_SIZE).forEach { chunk ->
                val ops = ArrayList<ContentProviderOperation>()
                for (contact in chunk) {
                    val rawId = existingRawIdByStableId[contact.stableId] ?: continue
                    ops.add(
                        ContentProviderOperation.newDelete(syncAdapterUri(ContactsContract.Data.CONTENT_URI))
                            .withSelection("${ContactsContract.Data.RAW_CONTACT_ID} = ?", arrayOf(rawId.toString()))
                            .build(),
                    )
                    ops.add(
                        ContentProviderOperation.newUpdate(syncAdapterUri(ContactsContract.RawContacts.CONTENT_URI))
                            .withSelection("${ContactsContract.RawContacts._ID} = ?", arrayOf(rawId.toString()))
                            .withValue(ContactsContract.RawContacts.SOURCE_ID, contact.stableId)
                            .withValue(ContactsContract.RawContacts.SYNC1, contact.stableId)
                            .withValue(ContactsContract.RawContacts.SYNC2, contact.contentHash)
                            .withValue(ContactsContract.RawContacts.DIRTY, 0)
                            .build(),
                    )
                    appendContactDataOps(ops, contact, rawContactBackRef = null, rawContactId = rawId)
                }
                if (ops.isNotEmpty()) {
                    cr.applyBatch(ContactsContract.AUTHORITY, ops)
                }
            }

            // Apply hard deletions via CALLER_IS_SYNCADAPTER=true (including any duplicate raw rows)
            val allRawIdsToDelete = buildList {
                toDelete.mapNotNullTo(this) { existingRawIdByStableId[it] }
                addAll(duplicateRawIdsToCleanup)
            }
            allRawIdsToDelete.chunked(BATCH_SIZE).forEach { chunk ->
                val ops = ArrayList<ContentProviderOperation>()
                for (rawId in chunk) {
                    ops.add(
                        ContentProviderOperation.newDelete(syncAdapterUri(ContactsContract.RawContacts.CONTENT_URI))
                            .withSelection("${ContactsContract.RawContacts._ID} = ?", arrayOf(rawId.toString()))
                            .build(),
                    )
                }
                if (ops.isNotEmpty()) {
                    cr.applyBatch(ContactsContract.AUTHORITY, ops)
                }
            }

            // Notify ContactsProvider observers (WhatsApp, Phone, Google Contacts) immediately
            if (toInsert.isNotEmpty() || toUpdate.isNotEmpty() || allRawIdsToDelete.isNotEmpty()) {
                runCatching {
                    cr.notifyChange(ContactsContract.Contacts.CONTENT_URI, null)
                    cr.notifyChange(ContactsContract.RawContacts.CONTENT_URI, null)
                    cr.notifyChange(ContactsContract.Data.CONTENT_URI, null)
                }
            }

            LocalCrashLogger.recordInfo(
                context,
                "WorkContactsWriter",
                "Synced contacts into Work Landian account: +${toInsert.size} ~${toUpdate.size} -${toDelete.size} =$unchanged",
            )

            ContactSyncSummary(
                inserted = toInsert.size,
                updated = toUpdate.size,
                deleted = toDelete.size,
                unchanged = unchanged,
            )
        } catch (e: Exception) {
            LocalCrashLogger.recordException(context, "WorkContactsWriter.applyMirror", e)
            ContactSyncSummary(error = e.message ?: "Contact write failed")
        }
    }

    private fun appendContactDataOps(
        ops: ArrayList<ContentProviderOperation>,
        contact: ContactRecord,
        rawContactBackRef: Int?,
        rawContactId: Long?,
    ) {
        fun builder(): ContentProviderOperation.Builder {
            val b = ContentProviderOperation.newInsert(syncAdapterUri(ContactsContract.Data.CONTENT_URI))
            if (rawContactBackRef != null) {
                b.withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, rawContactBackRef)
            } else if (rawContactId != null) {
                b.withValue(ContactsContract.Data.RAW_CONTACT_ID, rawContactId)
            }
            return b
        }

        if (contact.displayName.isNotBlank() || contact.givenName.isNotBlank() || contact.familyName.isNotBlank()) {
            val nameOp = builder()
                .withValue(
                    ContactsContract.Data.MIMETYPE,
                    ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE,
                )
            if (contact.displayName.isNotBlank()) {
                nameOp.withValue(ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME, contact.displayName)
            }
            if (contact.givenName.isNotBlank()) {
                nameOp.withValue(ContactsContract.CommonDataKinds.StructuredName.GIVEN_NAME, contact.givenName)
            }
            if (contact.familyName.isNotBlank()) {
                nameOp.withValue(ContactsContract.CommonDataKinds.StructuredName.FAMILY_NAME, contact.familyName)
            }
            ops.add(nameOp.build())
        }

        for (phone in contact.phones) {
            val typeInt = when (phone.label.uppercase()) {
                "HOME" -> ContactsContract.CommonDataKinds.Phone.TYPE_HOME
                "WORK" -> ContactsContract.CommonDataKinds.Phone.TYPE_WORK
                "MAIN" -> ContactsContract.CommonDataKinds.Phone.TYPE_MAIN
                else -> ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE
            }
            val phoneOp = builder()
                .withValue(
                    ContactsContract.Data.MIMETYPE,
                    ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE,
                )
                .withValue(ContactsContract.CommonDataKinds.Phone.NUMBER, phone.number)
                .withValue(ContactsContract.CommonDataKinds.Phone.TYPE, typeInt)
            // Only supply NORMALIZED_NUMBER for strict E.164 (+...) values so local numbers
            // (e.g. 0170...) receive Android's SIM-country E.164 normalization for WhatsApp.
            if (phone.normalized.startsWith("+")) {
                phoneOp.withValue(ContactsContract.CommonDataKinds.Phone.NORMALIZED_NUMBER, phone.normalized)
            }
            ops.add(phoneOp.build())
        }

        for (email in contact.emails) {
            val typeInt = when (email.label.uppercase()) {
                "WORK" -> ContactsContract.CommonDataKinds.Email.TYPE_WORK
                else -> ContactsContract.CommonDataKinds.Email.TYPE_HOME
            }
            ops.add(
                builder()
                    .withValue(
                        ContactsContract.Data.MIMETYPE,
                        ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE,
                    )
                    .withValue(ContactsContract.CommonDataKinds.Email.ADDRESS, email.address)
                    .withValue(ContactsContract.CommonDataKinds.Email.TYPE, typeInt)
                    .build(),
            )
        }

        if (contact.organization.isNotBlank()) {
            ops.add(
                builder()
                    .withValue(
                        ContactsContract.Data.MIMETYPE,
                        ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE,
                    )
                    .withValue(ContactsContract.CommonDataKinds.Organization.COMPANY, contact.organization)
                    .withValue(
                        ContactsContract.CommonDataKinds.Organization.TYPE,
                        ContactsContract.CommonDataKinds.Organization.TYPE_WORK,
                    )
                    .build(),
            )
        }

        if (contact.notes.isNotBlank()) {
            ops.add(
                builder()
                    .withValue(
                        ContactsContract.Data.MIMETYPE,
                        ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE,
                    )
                    .withValue(ContactsContract.CommonDataKinds.Note.NOTE, contact.notes)
                    .build(),
            )
        }
    }
}
