package com.example.solarshadecontroller.data.settings

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.example.solarshadecontroller.BuildConfig
import org.json.JSONArray
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal data class NanoConnection(val ssid: String, val password: String, val token: String) {
    val valid: Boolean get() =
        ssid.isNotBlank() && ssid.toByteArray(Charsets.UTF_8).size <= 32 &&
            password.length in 8..63 && token.length in 8..128

    companion object {
        val defaults = NanoConnection(BuildConfig.NANO_SSID, BuildConfig.NANO_PASSWORD, BuildConfig.NANO_API_TOKEN)
    }
}

internal class NanoConnectionStore(context: Context) {
    private val preferences = context.getSharedPreferences("nano_connection", Context.MODE_PRIVATE)

    fun read(): NanoConnection {
        val stored = preferences.getString("credentials", null) ?: return NanoConnection.defaults
        return runCatching {
            val (iv, encrypted) = stored.split('.', limit = 2)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)))
            val data = JSONArray(cipher.doFinal(Base64.decode(encrypted, Base64.NO_WRAP)).decodeToString())
            NanoConnection(data.getString(0), data.getString(1), data.getString(2)).takeIf { it.valid }
                ?: NanoConnection.defaults
        }.getOrDefault(NanoConnection.defaults)
    }

    fun save(connection: NanoConnection) {
        require(connection.valid)
        if (connection == NanoConnection.defaults) {
            check(preferences.edit().remove("credentials").commit())
            return
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val plain = JSONArray(listOf(connection.ssid, connection.password, connection.token)).toString().encodeToByteArray()
        val stored = Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + "." +
            Base64.encodeToString(cipher.doFinal(plain), Base64.NO_WRAP)
        check(preferences.edit().putString("credentials", stored).commit())
    }

    private fun key(): SecretKey {
        val alias = "solar_shade_nano_connection"
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build())
        return generator.generateKey()
    }
}
