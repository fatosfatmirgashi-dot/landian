package eu.reluxgroup.landian.core.contacts

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import eu.reluxgroup.landian.rust.ContactEmail
import eu.reluxgroup.landian.rust.ContactPhone
import eu.reluxgroup.landian.rust.ContactRecord
import eu.reluxgroup.landian.rust.computeContactContentHash
import eu.reluxgroup.landian.rust.computeContactStableId
import eu.reluxgroup.landian.rust.normalizePhoneNumber

/**
 * Reads contacts and group labels from the Personal profile's ContactsContract (requires READ_CONTACTS)
 * and builds canonical Rust `ContactRecord` objects for diffing and transfer to Work.
 */
object PersonalContactsReader {

    fun hasReadPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) ==
            PackageManager.PERMISSION_GRANTED

    fun readAvailableLabels(context: Context): List<String> {
        if (!hasReadPermission(context)) return emptyList()
        val labels = linkedSetOf<String>()
        val projection = arrayOf(
            ContactsContract.Groups.TITLE,
            ContactsContract.Groups.DELETED,
            ContactsContract.Groups.AUTO_ADD,
            ContactsContract.Groups.SYSTEM_ID,
        )
        runCatching {
            context.contentResolver.query(
                ContactsContract.Groups.CONTENT_URI,
                projection,
                "${ContactsContract.Groups.DELETED} = 0",
                null,
                "${ContactsContract.Groups.TITLE} ASC",
            )?.use { c ->
                val titleIdx = c.getColumnIndex(ContactsContract.Groups.TITLE)
                val sysIdx = c.getColumnIndex(ContactsContract.Groups.SYSTEM_ID)
                while (c.moveToNext()) {
                    val title = c.getString(titleIdx)?.trim().orEmpty()
                    val sysId = c.getString(sysIdx).orEmpty()
                    if (title.isNotEmpty() && !title.startsWith("System Group:") && sysId != "Contacts") {
                        labels.add(title)
                    }
                }
            }
        }
        return labels.sorted()
    }

    fun readAllPersonalContacts(context: Context): List<ContactRecord> {
        if (!hasReadPermission(context)) return emptyList()
        val cr = context.contentResolver

        // 1) Map group ID -> label title
        val groupTitleById = mutableMapOf<Long, String>()
        runCatching {
            cr.query(
                ContactsContract.Groups.CONTENT_URI,
                arrayOf(ContactsContract.Groups._ID, ContactsContract.Groups.TITLE),
                "${ContactsContract.Groups.DELETED} = 0",
                null,
                null,
            )?.use { c ->
                val idIdx = c.getColumnIndex(ContactsContract.Groups._ID)
                val titleIdx = c.getColumnIndex(ContactsContract.Groups.TITLE)
                while (c.moveToNext()) {
                    val id = c.getLong(idIdx)
                    val title = c.getString(titleIdx)?.trim().orEmpty()
                    if (title.isNotEmpty()) groupTitleById[id] = title
                }
            }
        }

        // 2) Load contact ID -> (lookupKey, displayName)
        data class MutableBuilder(
            val lookupKey: String,
            var displayName: String,
            var givenName: String = "",
            var familyName: String = "",
            var organization: String = "",
            var notes: String = "",
            val phones: MutableList<ContactPhone> = mutableListOf(),
            val emails: MutableList<ContactEmail> = mutableListOf(),
            val labels: LinkedHashSet<String> = linkedSetOf(),
        )

        val builders = linkedMapOf<Long, MutableBuilder>()
        runCatching {
            cr.query(
                ContactsContract.Contacts.CONTENT_URI,
                arrayOf(
                    ContactsContract.Contacts._ID,
                    ContactsContract.Contacts.LOOKUP_KEY,
                    ContactsContract.Contacts.DISPLAY_NAME_PRIMARY,
                ),
                null,
                null,
                null,
            )?.use { c ->
                val idIdx = c.getColumnIndex(ContactsContract.Contacts._ID)
                val lookupIdx = c.getColumnIndex(ContactsContract.Contacts.LOOKUP_KEY)
                val nameIdx = c.getColumnIndex(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY)
                while (c.moveToNext()) {
                    val id = c.getLong(idIdx)
                    val lookup = c.getString(lookupIdx).orEmpty()
                    val display = c.getString(nameIdx)?.trim().orEmpty()
                    builders[id] = MutableBuilder(lookupKey = lookup, displayName = display)
                }
            }
        }
        if (builders.isEmpty()) return emptyList()

        // 3) Single pass over ContactsContract.Data for names, phones, emails, orgs, notes, groups
        val dataProjection = arrayOf(
            ContactsContract.Data.CONTACT_ID,
            ContactsContract.Data.MIMETYPE,
            ContactsContract.Data.DATA1,
            ContactsContract.Data.DATA2,
            ContactsContract.Data.DATA3,
        )
        runCatching {
            cr.query(
                ContactsContract.Data.CONTENT_URI,
                dataProjection,
                null,
                null,
                null,
            )?.use { c ->
                val cidIdx = c.getColumnIndex(ContactsContract.Data.CONTACT_ID)
                val mimeIdx = c.getColumnIndex(ContactsContract.Data.MIMETYPE)
                val d1Idx = c.getColumnIndex(ContactsContract.Data.DATA1)
                val d2Idx = c.getColumnIndex(ContactsContract.Data.DATA2)
                val d3Idx = c.getColumnIndex(ContactsContract.Data.DATA3)

                while (c.moveToNext()) {
                    val contactId = c.getLong(cidIdx)
                    val b = builders[contactId] ?: continue
                    val mime = c.getString(mimeIdx) ?: continue
                    val d1 = c.getString(d1Idx).orEmpty()
                    val d2 = c.getString(d2Idx).orEmpty()
                    val d3 = c.getString(d3Idx).orEmpty()

                    when (mime) {
                        ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE -> {
                            if (b.givenName.isEmpty() && d2.isNotBlank()) b.givenName = d2.trim()
                            if (b.familyName.isEmpty() && d3.isNotBlank()) b.familyName = d3.trim()
                            if (b.displayName.isEmpty() && d1.isNotBlank()) b.displayName = d1.trim()
                        }
                        ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE -> {
                            val num = d1.trim()
                            val norm = normalizePhoneNumber(num)
                            if (norm.isNotEmpty() && b.phones.none { it.normalized == norm }) {
                                val typeInt = d2.toIntOrNull() ?: ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE
                                val label = when (typeInt) {
                                    ContactsContract.CommonDataKinds.Phone.TYPE_HOME -> "HOME"
                                    ContactsContract.CommonDataKinds.Phone.TYPE_WORK -> "WORK"
                                    ContactsContract.CommonDataKinds.Phone.TYPE_MAIN -> "MAIN"
                                    else -> "MOBILE"
                                }
                                b.phones.add(ContactPhone(number = num, normalized = norm, label = label))
                            }
                        }
                        ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE -> {
                            val addr = d1.trim()
                            if (addr.isNotEmpty() && b.emails.none { it.address.equals(addr, ignoreCase = true) }) {
                                val typeInt = d2.toIntOrNull() ?: ContactsContract.CommonDataKinds.Email.TYPE_HOME
                                val label = when (typeInt) {
                                    ContactsContract.CommonDataKinds.Email.TYPE_WORK -> "WORK"
                                    else -> "HOME"
                                }
                                b.emails.add(ContactEmail(address = addr, label = label))
                            }
                        }
                        ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE -> {
                            if (b.organization.isEmpty() && d1.isNotBlank()) b.organization = d1.trim()
                        }
                        ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE -> {
                            if (b.notes.isEmpty() && d1.isNotBlank()) b.notes = d1.trim()
                        }
                        ContactsContract.CommonDataKinds.GroupMembership.CONTENT_ITEM_TYPE -> {
                            val gid = d1.toLongOrNull() ?: continue
                            val title = groupTitleById[gid] ?: continue
                            b.labels.add(title)
                        }
                    }
                }
            }
        }

        return builders.values
            .filter { it.phones.isNotEmpty() || it.emails.isNotEmpty() || it.displayName.isNotBlank() }
            .map { b ->
                val primaryEndpoint = b.phones.firstOrNull()?.normalized
                    ?: b.emails.firstOrNull()?.address
                    ?: ""
                val stableId = computeContactStableId(b.lookupKey, b.displayName, primaryEndpoint)
                val record = ContactRecord(
                    stableId = stableId,
                    sourceKey = b.lookupKey,
                    displayName = b.displayName,
                    givenName = b.givenName,
                    familyName = b.familyName,
                    organization = b.organization,
                    phones = b.phones,
                    emails = b.emails,
                    labels = b.labels.toList(),
                    notes = b.notes,
                    contentHash = "",
                )
                record.copy(contentHash = computeContactContentHash(record))
            }
    }
}
