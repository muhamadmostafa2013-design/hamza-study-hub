package com.hamza.studyhub.family

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Portable versioned encrypted backup; no school tokens or legacy feed are included by caller. */
object FamilyBackup {
    const val MAX_PLAINTEXT = 4 * 1024 * 1024
    private val magic = byteArrayOf(0x53,0x46,0x48,0x42,1)
    private const val SALT = 16
    private const val NONCE = 12
    private const val TAG = 16
    private val headerSize = magic.size + SALT + NONCE
    val maxFileSize = MAX_PLAINTEXT + headerSize + TAG
    private val random = SecureRandom()
    private fun cipher(mode: Int, password: CharArray, header: ByteArray): Cipher {
        require(password.size in 12..256)
        val salt = header.copyOfRange(magic.size,magic.size+SALT)
        val iv = header.copyOfRange(magic.size+SALT,headerSize)
        val spec = PBEKeySpec(password,salt,600_000,256)
        val bytes = try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded } finally { spec.clearPassword() }
        return try { Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(mode, SecretKeySpec(bytes,"AES"),GCMParameterSpec(TAG*8,iv)); updateAAD(header)
        } } finally { bytes.fill(0) }
    }
    fun encrypt(payload: ByteArray, password: CharArray): ByteArray {
        require(payload.size in 1..MAX_PLAINTEXT)
        val header = magic + ByteArray(SALT+NONCE).also(random::nextBytes)
        return header + cipher(Cipher.ENCRYPT_MODE,password,header).doFinal(payload)
    }
    fun decrypt(blob: ByteArray, password: CharArray): ByteArray {
        require(blob.size in (headerSize+TAG+1)..maxFileSize)
        require(blob.copyOfRange(0,magic.size).contentEquals(magic))
        val header = blob.copyOfRange(0,headerSize)
        return cipher(Cipher.DECRYPT_MODE,password,header).doFinal(blob,headerSize,blob.size-headerSize)
    }
    fun decodeUtf8(bytes: ByteArray): String = Charsets.UTF_8.newDecoder()
        .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
        .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
        .decode(java.nio.ByteBuffer.wrap(bytes)).toString()
    fun readBounded(input: InputStream, limit: Int = maxFileSize): ByteArray {
        require(limit in 1..maxFileSize)
        val out = ByteArrayOutputStream(); val buffer = ByteArray(8192)
        while(true) {
            val n = input.read(buffer)
            if(n < 0) break
            require(n > 0 && out.size() <= limit-n) { "Oversize or invalid stream" }
            out.write(buffer,0,n)
        }
        return out.toByteArray()
    }
}
