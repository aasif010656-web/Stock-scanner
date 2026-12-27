package com.abdulasif.pdtstockscanner.data

import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Matches the existing FHL ELECTRONICS password format:
 *   h1$<16-char lowercase hex salt>$<64-char sha256(salt + "|" + plain)>
 * Also accepts legacy plaintext entries until Admin runs "Secure all passwords".
 */
object PasswordUtil {
    private val HASH_REGEX = Regex("^h1\\$[0-9a-f]{16}\\$[0-9a-f]{64}$")
    private val random = SecureRandom()

    const val LOGIN_MAX_FAILS = 5
    const val LOGIN_LOCK_MS = 60_000L

    fun isHashed(value: String?): Boolean = !value.isNullOrEmpty() && HASH_REGEX.matches(value)

    fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(Charsets.UTF_8))
        return buildString(digest.size * 2) {
            for (b in digest) append("%02x".format(b.toInt() and 0xFF))
        }
    }

    fun hashPassword(plain: String): String {
        val saltBytes = ByteArray(8)
        random.nextBytes(saltBytes)
        val salt = buildString(16) {
            for (b in saltBytes) append("%02x".format(b.toInt() and 0xFF))
        }
        return "h1$$salt$${sha256Hex("$salt|$plain")}"
    }

    fun verifyPassword(stored: String?, entered: String?): Boolean {
        val s = stored ?: ""
        val e = entered ?: ""
        if (s.isEmpty()) return false
        if (isHashed(s)) {
            val parts = s.split('$')
            if (parts.size != 3) return false
            return sha256Hex("${parts[1]}|$e") == parts[2]
        }
        return s == e
    }
}
