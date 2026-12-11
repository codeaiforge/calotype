// SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
package com.codeaiforge.calotype.shared.c2pa

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import android.util.Log
import java.io.File
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import org.json.JSONObject
import uniffi.calotype_ffi.ClaimSigner
import uniffi.calotype_ffi.FfiException
import uniffi.calotype_ffi.c2paCertificate
import uniffi.calotype_ffi.signJpeg

private const val TAG = "CalotypeC2pa"
private const val ALIAS = "calotype-c2pa"
private const val KEYSTORE = "AndroidKeyStore"

/** Where the record notes the credentials; `strong_box` says if the key lives in a security chip. */
const val CREDENTIALS_KEY = "content_credentials"

/**
 * Content Credentials (C2PA, ADR-0010): a JPEG signed with a P-256 key that the Android Keystore
 * holds (in StrongBox when the phone has one) and never releases. The key's certificate is made
 * once by the core and kept in app-private storage beside the key's alias.
 */
class ContentCredentials(filesDir: File) {
    private val certFile = File(filesDir, "c2pa/cert.pem")

    /**
     * [jpeg] with credentials built from [recordJson], and the record noting them. If signing
     * fails both come back unchanged: the photo matters more than its signature.
     */
    fun attach(jpeg: ByteArray, recordJson: String): Pair<ByteArray, String> = synchronized(LOCK) {
        try {
            val key = key()
            val signer = KeystoreSigner(key)
            val cert = certFile.takeIf { it.exists() }?.readText() ?: c2paCertificate(signer).also {
                certFile.parentFile?.mkdirs()
                certFile.writeText(it)
            }
            val signed = signJpeg(jpeg, recordJson, cert, signer)
            val noted = JSONObject(recordJson).put(CREDENTIALS_KEY, JSONObject().put("strong_box", key.inStrongBox)).toString()
            signed to noted
        } catch (
            // Keystore, certificate or manifest: any failure leaves the photo unsigned.
            @Suppress("TooGenericExceptionCaught") e: Exception
        ) {
            Log.w(TAG, "photo saved without Content Credentials", e)
            jpeg to recordJson
        }
    }

    private class Key(val private: PrivateKey, val public: ByteArray, val inStrongBox: Boolean)

    private fun key(): Key {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        if (!store.containsAlias(ALIAS)) {
            // A new key needs a new certificate.
            certFile.delete()
            try {
                generate(strongBox = true)
            } catch (_: StrongBoxUnavailableException) {
                generate(strongBox = false)
            }
        }
        val entry = store.getEntry(ALIAS, null) as KeyStore.PrivateKeyEntry
        val info = KeyFactory.getInstance(entry.privateKey.algorithm, KEYSTORE).getKeySpec(entry.privateKey, KeyInfo::class.java)
        return Key(entry.privateKey, entry.certificate.publicKey.encoded, info.securityLevel == KeyProperties.SECURITY_LEVEL_STRONGBOX)
    }

    private fun generate(strongBox: Boolean) {
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, KEYSTORE).apply {
            initialize(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_SHA256)
                    .setIsStrongBoxBacked(strongBox)
                    .build()
            )
        }.generateKeyPair()
    }

    private class KeystoreSigner(private val key: Key) : ClaimSigner {
        override fun publicKey(): ByteArray = key.public

        override fun sign(data: ByteArray): ByteArray = try {
            Signature.getInstance("SHA256withECDSA").run {
                initSign(key.private)
                update(data)
                sign()
            }
        } catch (
            // UniFFI errors carry only a message across; the cause is logged here.
            @Suppress("TooGenericExceptionCaught", "SwallowedException") e: Exception
        ) {
            Log.w(TAG, "Keystore signing failed", e)
            throw FfiException.Signing(e.toString())
        }
    }

    private companion object {
        /** Capture and re-develop may sign at once; one key generation is enough. */
        val LOCK = Any()
    }
}
