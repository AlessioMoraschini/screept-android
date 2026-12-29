package com.amdesigndevelopment.screept

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import screept.crypter.engine.Identity
import screept.crypter.engine.OpenIdentity
import screept.crypter.link.LinkBackup
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Where the private key of this phone lives: the same password protected file as on the desktop (Argon2id + AES-256-GCM).
 * To let the chat come back by itself (after a restart, or when Android closes it) the private key can be kept too, sealed
 * by a key that never leaves the Android Keystore: not the password, and no slow Argon2id at every start. Nothing here is ever part of a backup.
 */
class Vault(context: Context) {

    val dir: File = File(context.noBackupFilesDir, "chat").apply { mkdirs() }
    val keyFile = File(dir, "screept_identity.key")
    private val prefs = context.getSharedPreferences("unlock", Context.MODE_PRIVATE)

    val exists get() = keyFile.isFile
    val opensAlone get() = exists && (prefs.contains(SEALED_KEY) || prefs.contains(SEALED))

    fun create(password: CharArray): Identity = Identity.generate().also { it.save(keyFile, password) }

    fun open(password: CharArray): Identity = Identity.load(keyFile, password)

    /** Null when the key is not kept, or the Keystore lost its key (then the user types it again) */
    fun openAlone(): Identity? {
        val direct = prefs.getString(SEALED_KEY, null)
        val sealed = direct ?: prefs.getString(SEALED, null) ?: return null
        return try {
            val bytes = Base64.decode(sealed, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, keystoreKey(), GCMParameterSpec(128, bytes, 0, IV_BYTES))
            val plain = cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES)
            if (direct != null) return try { OpenIdentity.of(plain) } finally { plain.fill(0) }
            // until 0.6.1 the password was kept: from now on the key, and the password goes
            val chars = Charsets.UTF_8.decode(ByteBuffer.wrap(plain))
            val password = CharArray(chars.remaining()).also { chars.get(it) }
            try {
                open(password).also(::remember)
            } finally {
                plain.fill(0)
                password.fill('\u0000')
            }
        } catch (e: GeneralSecurityException) {
            forget()
            null
        }
    }

    fun remember(id: Identity) {
        val plain = OpenIdentity.bytes(id)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, keystoreKey())
        prefs.edit { putString(SEALED_KEY, Base64.encodeToString(cipher.iv + cipher.doFinal(plain), Base64.NO_WRAP)); remove(SEALED) }
        plain.fill(0)
    }

    fun forget() = prefs.edit { remove(SEALED); remove(SEALED_KEY) }

    /** A forgotten password: everything is put aside with the date in the name, as on the desktop. Nothing is deleted. */
    fun startAgain() {
        forget()
        putAside()
        dir.mkdirs()
    }

    private fun putAside(): File {
        val aside = File(dir.parentFile, "chat_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(Date()) + ".old")
        if (!dir.renameTo(aside)) throw IOException("Cannot create $aside")
        return aside
    }

    /** Begins again from a backup, of a phone or of a PC. What was here is put aside, and only once the whole backup has been opened. */
    fun restore(from: InputStream, password: CharArray): Identity {
        val staging = File(dir.parentFile, "restore")
        staging.deleteRecursively()
        val id = LinkBackup.restore(from, password, staging, keyFile.name) { me -> Archive(staging, me).let { a -> LinkBackup.Lines(a::restore) } }
        try {
            val aside = putAside()
            if (!staging.renameTo(dir)) {
                aside.renameTo(dir)
                throw IOException("Cannot create $dir")
            }
            if (!File(aside, keyFile.name).isFile) aside.deleteRecursively() // a new installation: nothing was there
            forget()
            return id
        } catch (e: IOException) {
            id.clear()
            staging.deleteRecursively()
            throw e
        }
    }

    private fun keystoreKey(): SecretKey {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).apply {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256).build()
            )
        }.generateKey()
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "screept.unlock"
        const val SEALED = "sealed"
        const val SEALED_KEY = "sealed_key"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
    }
}
