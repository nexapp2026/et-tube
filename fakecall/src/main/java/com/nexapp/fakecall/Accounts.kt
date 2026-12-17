package com.nexapp.fakecall

import android.accounts.AbstractAccountAuthenticator
import android.accounts.Account
import android.accounts.AccountAuthenticatorResponse
import android.accounts.AccountManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.IBinder

/** Made-up accounts of the Google kind, on a cloud phone that has no Google services. Test only. */
class Accounts : Service() {
    private val answers by lazy {
        object : AbstractAccountAuthenticator(this) {
            override fun editProperties(r: AccountAuthenticatorResponse?, t: String?): Bundle? = null
            override fun addAccount(r: AccountAuthenticatorResponse?, t: String?, a: String?, f: Array<out String>?, o: Bundle?): Bundle? = null
            override fun confirmCredentials(r: AccountAuthenticatorResponse?, a: Account?, o: Bundle?): Bundle? = null
            override fun getAuthToken(r: AccountAuthenticatorResponse?, a: Account?, t: String?, o: Bundle?): Bundle? = null
            override fun getAuthTokenLabel(t: String?): String? = null
            override fun updateCredentials(r: AccountAuthenticatorResponse?, a: Account?, t: String?, o: Bundle?): Bundle? = null
            override fun hasFeatures(r: AccountAuthenticatorResponse?, a: Account?, f: Array<out String>?): Bundle? = null
        }
    }

    override fun onBind(intent: Intent?): IBinder? = answers.iBinder
}

class AddAccounts : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val m = AccountManager.get(c)
        for (n in listOf("et.tube.lab.one.7731@gmail.com", "et.tube.lab.two.7731@gmail.com")) {
            android.util.Log.i("FakeAccounts", "added=" + m.addAccountExplicitly(Account(n, "com.google"), null, null))
        }
    }
}
