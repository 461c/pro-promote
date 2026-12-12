package com.propromote.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONArray
import org.json.JSONObject

internal data class Settings(val profiles: List<Profile> = listOf(Profile()), val active: Int = 0) {
    val current get() = profiles[active]
}

internal class SettingsRepository(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val alias = "workshop-profiles-v1"
    private fun secret(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias,null) as? SecretKey)?.let { return it }
        val spec = KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore")
            .apply { init(spec) }.generateKey()
    }

    fun load(): Settings {
        val saved = prefs.getString("profiles3",null)
        if (saved == null) {
            val old = Profile(base = prefs.getString("base","https://api.openai.com/v1").orEmpty(),
                key = prefs.getString("key","").orEmpty(), model = prefs.getString("model","").orEmpty(),
                extra = prefs.getString("extra_json","{}").orEmpty())
            return Settings(listOf(old)).also { if (prefs.contains("key")) save(it) }
        }
        val data = Base64.decode(saved,Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,secret(),GCMParameterSpec(128,data,0,12))
        val obj = JSONObject(String(cipher.doFinal(data,12,data.size - 12),Charsets.UTF_8))
        val list = obj.getJSONArray("profiles")
        return Settings(List(list.length()) { i ->
            val p = list.getJSONObject(i)
            Profile(p.getString("name"),p.getString("base"),p.getString("key"),p.getString("model"),
                p.getString("extra"),p.optString("system",""),p.optBoolean("stream",true),p.optString("format","自动"))
        }, obj.getInt("active"))
    }

    fun save(settings: Settings) {
        val list = JSONArray()
        settings.profiles.forEach { p ->
            list.put(JSONObject().put("name",p.name).put("base",p.base).put("key",p.key)
                .put("model",p.model).put("extra",p.extra).put("system",p.system)
                .put("stream",p.stream).put("format",p.format))
        }
        val payload = JSONObject().put("profiles", list).put("active",settings.active).toString()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,secret())
        check(cipher.iv.size == 12)
        val encrypted = Base64.encodeToString(cipher.iv + cipher.doFinal(payload.toByteArray()), Base64.NO_WRAP)
        check(prefs.edit().putString("profiles3",encrypted).remove("key").remove("base")
            .remove("model").remove("extra_json").commit())
    }

    fun reset() {
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(alias)
        check(prefs.edit().remove("profiles3").remove("key").remove("base")
            .remove("model").remove("extra_json").commit())
    }
}
