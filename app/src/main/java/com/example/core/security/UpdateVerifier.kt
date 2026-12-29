package com.example.core.security

import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

/**
 * Safe update integrity verification helper.
 * Ensures updates are never downloaded/installed from untrusted sources or with mismatched SHA-256 checksums.
 */
object UpdateVerifier {
    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { fis ->
            val buffer = ByteArray(8192)
            while (true) {
                val read = fis.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun verifyChecksum(file: File, expectedSha256: String): Boolean {
        if (!file.exists() || expectedSha256.length != 64) return false
        return sha256Hex(file).equals(expectedSha256.trim(), ignoreCase = true)
    }

    fun isNewerVersion(current: String, candidate: String): Boolean {
        val cur = current.split(".").mapNotNull { it.toIntOrNull() }
        val cand = candidate.split(".").mapNotNull { it.toIntOrNull() }
        val len = maxOf(cur.size, cand.size)
        for (i in 0 until len) {
            val a = cur.getOrElse(i) { 0 }
            val b = cand.getOrElse(i) { 0 }
            if (b > a) return true
            if (b < a) return false
        }
        return false
    }
}
