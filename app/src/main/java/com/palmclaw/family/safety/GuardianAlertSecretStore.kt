package com.palmclaw.family.safety

import android.content.Context
import com.palmclaw.config.SecureStringStore

/** Secret storage for guardian alert destinations (e.g. Telegram bot token). Never in Room. */
interface GuardianAlertSecretStore {
    fun get(secretRef: String): String?
    fun put(secretRef: String, value: String?)
    fun remove(secretRef: String)
}

class SecureGuardianAlertSecretStore(context: Context) : GuardianAlertSecretStore {
    private val secure = SecureStringStore(context.applicationContext)
    override fun get(secretRef: String): String? = secure.getString(secretRef)
    override fun put(secretRef: String, value: String?) = secure.putString(secretRef, value)
    override fun remove(secretRef: String) = secure.putString(secretRef, null)
}