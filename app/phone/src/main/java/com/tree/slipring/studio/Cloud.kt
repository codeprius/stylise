package com.tree.slipring.studio

import android.content.Context
import android.content.pm.PackageManager
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** The page's only way to the internet: Firebase's three addresses, and nothing else. */
class CloudLine(private val context: Context) {
    class Answer(val status: Int, val text: String)

    private val hosts = setOf("identitytoolkit.googleapis.com", "securetoken.googleapis.com", "firestore.googleapis.com")

    /** Lets the API key be limited to this app in the Google Cloud console. */
    private val signature by lazy {
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        val certificate = info.signingInfo!!.apkContentsSigners.first().toByteArray()
        MessageDigest.getInstance("SHA-1").digest(certificate).joinToString("") { "%02X".format(it) }
    }

    /** Status 0 means there was no connection. */
    fun send(method: String, address: String, body: String, bearer: String): Answer {
        val url = URL(address)
        if (url.protocol != "https" || url.host !in hosts || url.port != -1 || url.userInfo != null) return Answer(400, "")
        val line = url.openConnection() as HttpURLConnection
        return try {
            line.requestMethod = method
            line.instanceFollowRedirects = false
            line.connectTimeout = 15_000
            line.readTimeout = 30_000
            line.setRequestProperty("X-Android-Package", context.packageName)
            line.setRequestProperty("X-Android-Cert", signature)
            if (bearer.isNotEmpty()) line.setRequestProperty("Authorization", "Bearer $bearer")
            if (body.isNotEmpty()) {
                line.doOutput = true
                line.setRequestProperty("Content-Type", if (body[0] == '{') "application/json; charset=utf-8" else "application/x-www-form-urlencoded")
                line.outputStream.use { it.write(body.toByteArray()) }
            }
            val status = line.responseCode
            val stream = if (status in 200..299) line.inputStream else line.errorStream
            Answer(status, stream?.use { it.readBytes().toString(Charsets.UTF_8) } ?: "")
        } catch (e: java.io.IOException) {
            Answer(0, "")
        } finally {
            line.disconnect()
        }
    }
}

/** Keeps the sign-in on this phone, locked with a key that never leaves the phone's secure hardware. */
class Safe(context: Context) {
    private val file = File(context.noBackupFilesDir, "session")

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey("session", null) as? SecretKey)?.let { return it }
        val maker = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        maker.init(
            KeyGenParameterSpec.Builder("session", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build()
        )
        return maker.generateKey()
    }

    fun write(text: String) {
        if (text.isEmpty()) { file.delete(); return }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        file.writeBytes(cipher.iv + cipher.doFinal(text.toByteArray()))
    }

    fun read(): String = runCatching {
        val all = file.readBytes()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, all, 0, 12)) }
        String(cipher.doFinal(all, 12, all.size - 12))
    }.getOrDefault("")
}
