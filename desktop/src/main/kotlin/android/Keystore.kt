@file:Suppress("PackageDirectoryMismatch", "unused", "UNUSED_PARAMETER")

package android.security.keystore

import android.content.replaceFile
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.Key
import java.security.KeyStoreSpi
import java.security.Provider
import java.security.SecureRandom
import java.security.cert.Certificate
import java.security.spec.AlgorithmParameterSpec
import java.util.Collections
import java.util.Date
import javax.crypto.KeyGeneratorSpi
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

object KeyProperties {
    const val PURPOSE_ENCRYPT = 1
    const val PURPOSE_DECRYPT = 2
    const val BLOCK_MODE_GCM = "GCM"
    const val ENCRYPTION_PADDING_NONE = "NoPadding"
}

class KeyGenParameterSpec private constructor(val name: String) : AlgorithmParameterSpec {
    class Builder(private val name: String, purposes: Int) {
        fun setBlockModes(vararg modes: String) = this
        fun setEncryptionPaddings(vararg paddings: String) = this
        fun build() = KeyGenParameterSpec(name)
    }
}

/**
 * Stands in for the Android keystore: random AES keys, one file each, readable only by the user's
 * own account. That keeps API keys out of the settings files as plain text; it does not protect
 * them from other programs running as the same user.
 */
class LocalKeyStore(folder: File) : Provider("AndroidKeyStore", "1.0", "Keys kept in the user's folder") {
    init {
        dir = folder.apply { mkdirs(); lock(this, true) }
        put("KeyStore.AndroidKeyStore", Store::class.java.name)
        put("KeyGenerator.AES", Generator::class.java.name)
    }

    class Generator : KeyGeneratorSpi() {
        private var name = ""
        override fun engineInit(random: SecureRandom?) = Unit
        override fun engineInit(keysize: Int, random: SecureRandom?) = Unit
        override fun engineInit(params: AlgorithmParameterSpec?, random: SecureRandom?) { name = (params as KeyGenParameterSpec).name }
        override fun engineGenerateKey(): SecretKey {
            val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
            replaceFile(file(name), bytes)
            lock(file(name), false)
            return SecretKeySpec(bytes, "AES")
        }
    }

    class Store : KeyStoreSpi() {
        override fun engineGetKey(alias: String, password: CharArray?): Key? =
            file(alias).takeIf { it.exists() }?.let { SecretKeySpec(it.readBytes(), "AES") }
        override fun engineDeleteEntry(alias: String) { file(alias).delete() }
        override fun engineContainsAlias(alias: String) = file(alias).exists()
        override fun engineIsKeyEntry(alias: String) = file(alias).exists()
        override fun engineLoad(stream: InputStream?, password: CharArray?) = Unit
        override fun engineStore(stream: OutputStream?, password: CharArray?) = Unit
        override fun engineGetCertificateChain(alias: String): Array<Certificate>? = null
        override fun engineGetCertificate(alias: String): Certificate? = null
        override fun engineGetCreationDate(alias: String): Date? = null
        override fun engineSetKeyEntry(alias: String, key: Key, password: CharArray?, chain: Array<Certificate>?) = throw UnsupportedOperationException()
        override fun engineSetKeyEntry(alias: String, key: ByteArray, chain: Array<Certificate>?) = throw UnsupportedOperationException()
        override fun engineSetCertificateEntry(alias: String, cert: Certificate) = throw UnsupportedOperationException()
        override fun engineAliases(): java.util.Enumeration<String> = Collections.emptyEnumeration()
        override fun engineSize() = 0
        override fun engineIsCertificateEntry(alias: String) = false
        override fun engineGetCertificateAlias(cert: Certificate): String? = null
    }

    companion object {
        private lateinit var dir: File
        private fun file(name: String) = File(dir, "$name.key")
        private fun lock(f: File, folder: Boolean) {
            f.setReadable(false, false); f.setReadable(true, true)
            f.setWritable(false, false); f.setWritable(true, true)
            if (folder) { f.setExecutable(false, false); f.setExecutable(true, true) }
        }
    }
}
