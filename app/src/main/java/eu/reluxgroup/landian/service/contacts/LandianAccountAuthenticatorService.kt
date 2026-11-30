package eu.reluxgroup.landian.service.contacts

import android.accounts.AbstractAccountAuthenticator
import android.accounts.Account
import android.accounts.AccountAuthenticatorResponse
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.IBinder

/**
 * Local offline AccountAuthenticator for Landian's Work-profile Contacts account ("Landian").
 * Enables WhatsApp, Phone, and Contacts inside Work to display Personal contacts with names
 * without requiring any cloud account or network permission.
 */
class LandianAccountAuthenticatorService : Service() {

    companion object {
        const val ACCOUNT_NAME = "Landian"
        const val ACCOUNT_TYPE = "eu.reluxgroup.landian.contacts"
    }

    private lateinit var authenticator: LandianAuthenticator

    override fun onCreate() {
        super.onCreate()
        authenticator = LandianAuthenticator(this)
    }

    override fun onBind(intent: Intent?): IBinder = authenticator.iBinder

    private class LandianAuthenticator(context: Context) : AbstractAccountAuthenticator(context) {
        override fun editProperties(
            response: AccountAuthenticatorResponse?,
            accountType: String?,
        ): Bundle = Bundle()

        override fun addAccount(
            response: AccountAuthenticatorResponse?,
            accountType: String?,
            authTokenType: String?,
            requiredFeatures: Array<out String>?,
            options: Bundle?,
        ): Bundle = Bundle()

        override fun confirmCredentials(
            response: AccountAuthenticatorResponse?,
            account: Account?,
            options: Bundle?,
        ): Bundle? = null

        override fun getAuthToken(
            response: AccountAuthenticatorResponse?,
            account: Account?,
            authTokenType: String?,
            options: Bundle?,
        ): Bundle = Bundle()

        override fun getAuthTokenLabel(authTokenType: String?): String = ACCOUNT_NAME

        override fun updateCredentials(
            response: AccountAuthenticatorResponse?,
            account: Account?,
            authTokenType: String?,
            options: Bundle?,
        ): Bundle? = null

        override fun hasFeatures(
            response: AccountAuthenticatorResponse?,
            account: Account?,
            features: Array<out String>?,
        ): Bundle = Bundle().apply { putBoolean("booleanResult", false) }
    }
}
