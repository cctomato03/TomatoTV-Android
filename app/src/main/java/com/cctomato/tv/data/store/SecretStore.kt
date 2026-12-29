package com.cctomato.tv.data.store

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.cctomato.tv.util.Logger
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 密码加密存储：Android Keystore 托管 AES-GCM 密钥，密文落 SharedPreferences。
 * 对应鸿蒙版 Asset Store（系统级安全存储）；禁止明文落盘与日志打印。
 */
object SecretStore {
    private const val KEY_ALIAS = "tomato_tv_secret_key"
    private const val PREFS = "tomato_secrets"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128

    private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    private fun prefs() = appContext?.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized
    private fun key(): SecretKey? {
        try {
            val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = store.getKey(KEY_ALIAS, null) as? SecretKey
            if (existing != null) return existing
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            generator.init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
            return generator.generateKey()
        } catch (err: Exception) {
            Logger.error("SecretStore", "获取加密密钥失败", err)
            return null
        }
    }

    fun put(alias: String, value: String) {
        val p = prefs() ?: return
        if (value.isEmpty()) {
            p.edit().remove(alias).apply()
            return
        }
        try {
            val secretKey = key() ?: return
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey)
            val iv = cipher.iv
            val encrypted = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
            val combined = ByteArray(iv.size + encrypted.size)
            System.arraycopy(iv, 0, combined, 0, iv.size)
            System.arraycopy(encrypted, 0, combined, iv.size, encrypted.size)
            p.edit().putString(alias, Base64.encodeToString(combined, Base64.NO_WRAP)).apply()
        } catch (err: Exception) {
            Logger.error("SecretStore", "保存凭据失败", err)
        }
    }

    fun get(alias: String): String {
        val p = prefs() ?: return ""
        val stored = p.getString(alias, null) ?: return ""
        return try {
            val combined = Base64.decode(stored, Base64.NO_WRAP)
            if (combined.size <= IV_BYTES) return ""
            val secretKey = key() ?: return ""
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(TAG_BITS, combined, 0, IV_BYTES))
            val plain = cipher.doFinal(combined, IV_BYTES, combined.size - IV_BYTES)
            String(plain, Charsets.UTF_8)
        } catch (err: Exception) {
            Logger.warn("SecretStore", "读取凭据失败")
            ""
        }
    }

    fun remove(alias: String) {
        prefs()?.edit()?.remove(alias)?.apply()
    }
}
