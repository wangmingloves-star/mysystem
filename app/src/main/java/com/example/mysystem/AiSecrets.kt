package com.example.mysystem

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec

/** Private credentials shared by the native AI and pairing clients. */
class NativeSecrets(private val context: Context) {
    private val prefs = context.getSharedPreferences("native_credentials", Context.MODE_PRIVATE)
    private val legacy = context.getSharedPreferences("FlutterSecureStorage", Context.MODE_PRIVATE)
    private val store get() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private val alias = "mysystem.credentials.v1"

    private fun key(): SecretKey = synchronized(keyLock) {
        store.getKey(alias, null) as? SecretKey ?: KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }

    private fun legacyName(name: String) = "VGhpcyBpcyB0aGUgcHJlZml4IGZvciBhIHNlY3VyZSBzdG9yYWdlCg_" + name
    fun read(name: String): String? = synchronized(keyLock) {
        val raw = prefs.getString(name, null)
        if (raw != null) {
            val bytes = Base64.decode(raw, Base64.DEFAULT)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
            return@synchronized cipher.doFinal(bytes, 12, bytes.size - 12).toString(Charsets.UTF_8)
        }

        // Read the default RSA-wrapped AES format used by the previous Android release.
        val old = legacy.getString(legacyName(name), null) ?: return@synchronized null
        val wrapped = context.getSharedPreferences("FlutterSecureKeyStorage", Context.MODE_PRIVATE)
            .getString("VGhpcyBpcyB0aGUga2V5IGZvciBhIHNlY3VyZSBzdG9yYWdlIEFFUyBLZXkK", null)
            ?: error("旧版凭据的密钥不可用")
        val rsa = Cipher.getInstance("RSA/ECB/PKCS1Padding")
        rsa.init(Cipher.UNWRAP_MODE, store.getKey(context.packageName + ".FlutterSecureStoragePluginKey", null))
        val aes = rsa.unwrap(Base64.decode(wrapped, Base64.DEFAULT), "AES", Cipher.SECRET_KEY)
        val bytes = Base64.decode(old, Base64.DEFAULT)
        val cipher = Cipher.getInstance("AES/CBC/PKCS7Padding")
        cipher.init(Cipher.DECRYPT_MODE, aes, IvParameterSpec(bytes, 0, 16))
        cipher.doFinal(bytes, 16, bytes.size - 16).toString(Charsets.UTF_8)
    }

    fun write(name: String, value: String?) = synchronized(keyLock) {
        val edit = prefs.edit()
        if (value.isNullOrEmpty()) {
            check(legacy.edit().remove(legacyName(name)).commit())
            edit.remove(name)
        } else {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val bytes = cipher.iv + cipher.doFinal(value.toByteArray(Charsets.UTF_8))
            edit.putString(name, Base64.encodeToString(bytes, Base64.NO_WRAP))
        }
        check(edit.commit()) { "本机凭据保存失败" }
    }

    private companion object { val keyLock = Any() }
}
