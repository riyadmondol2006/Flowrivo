package com.riyadm.flowrivo.export

import java.io.ByteArrayInputStream
import java.math.BigInteger
import java.security.*
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** The person's own signing key. Android only accepts an update signed with the same one, so it is made once and kept. */
class SigningKey(val key: PrivateKey, val cert: X509Certificate) {
    val fingerprint: String get() = MessageDigest.getInstance("SHA-256").digest(cert.encoded).joinToString(":") { "%02X".format(it) }

    /** A standard PKCS #12 file, which keytool, apksigner and Android Studio also read. */
    fun save(password: CharArray): ByteArray = KeyStore.getInstance("PKCS12").run { load(null, null); setKeyEntry("flowrivo", key, password, arrayOf(cert)); val o = java.io.ByteArrayOutputStream(); store(o, password); o.toByteArray() }

    companion object {
        fun make(random: SecureRandom = SecureRandom()): SigningKey {
            val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(3072, random) }.generateKeyPair()
            // The name is public in every APK, so it holds a random tag and nothing about the person.
            val tag = ByteArray(4).also(random::nextBytes).joinToString("") { "%02x".format(it) }; val name = Der.seq(Der.set(Der.seq(Der.oid(0x55, 0x04, 0x03), Der.utf8("Flowrivo export $tag"))))
            val algorithm = Der.seq(Der.oid(0x2A, 0x86, 0x48, 0x86, 0xF7, 0x0D, 0x01, 0x01, 0x0B), Der.of(5)); val now = LocalDateTime.now(ZoneOffset.UTC)
            val body = Der.seq(Der.of(0xA0, Der.int(BigInteger.valueOf(2))), Der.int(BigInteger(63, random).setBit(62)), algorithm, name, Der.seq(Der.time(now.minusDays(1)), Der.time(now.plusYears(40))), name, pair.public.encoded)
            val sign = Signature.getInstance("SHA256withRSA").run { initSign(pair.private); update(body); sign() }
            return SigningKey(pair.private, certificate(Der.seq(body, algorithm, Der.of(3, byteArrayOf(0) + sign))))
        }
        fun certificate(der: ByteArray) = CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(der)) as X509Certificate
        fun of(pkcs8: ByteArray, cert: ByteArray): SigningKey { val c = certificate(cert); return SigningKey(KeyFactory.getInstance(c.publicKey.algorithm).generatePrivate(PKCS8EncodedKeySpec(pkcs8)), c) }

        fun open(file: ByteArray, password: CharArray): SigningKey {
            val ks = KeyStore.getInstance("PKCS12"); try { ks.load(ByteArrayInputStream(file), password) } catch (e: Exception) {
                // Older Android versions lack the ciphers newer Java tools use for these files.
                throw PackException(if (generateSequence<Throwable>(e) { it.cause }.any { it is NoSuchAlgorithmException }) "This phone can't read that kind of key file. Save the key again in the older PKCS #12 format, which keytool calls legacy" else "That didn't open. Check the password, and that the file is a .p12 or .pfx key", e)
            }
            val alias = ks.aliases().toList().firstOrNull(ks::isKeyEntry) ?: throw PackException("There is no signing key in that file")
            val key = try { ks.getKey(alias, password) as? PrivateKey } catch (e: Exception) { null } ?: throw PackException("The key inside has a different password from the file, so it can't be used"); val cert = ks.getCertificate(alias) as? X509Certificate ?: throw PackException("The key in that file has no certificate")
            if (key.algorithm != "RSA" && key.algorithm != "EC") throw PackException("That is a ${key.algorithm} key. Use an RSA or EC one"); return SigningKey(key, cert)
        }
    }
}

/** Just enough DER to write one self-signed certificate. Android has no public class for that. */
private object Der {
    fun of(tag: Int, vararg parts: ByteArray): ByteArray { val n = parts.sumOf { it.size }; val o = Out(); o.write(tag); if (n < 128) o.write(n) else { val b = BigInteger.valueOf(n.toLong()).toByteArray().dropWhile { it == 0.toByte() }; o.write(0x80 or b.size); b.forEach { o.write(it.toInt()) } }; parts.forEach(o::raw); return o.toByteArray() }
    fun seq(vararg p: ByteArray) = of(0x30, *p)
    fun set(vararg p: ByteArray) = of(0x31, *p)
    fun int(v: BigInteger) = of(2, v.toByteArray())
    fun oid(vararg b: Int) = of(6, ByteArray(b.size) { b[it].toByte() })
    fun utf8(s: String) = of(12, s.toByteArray())
    /** Certificates write years before 2050 with two digits and later ones with four. */
    fun time(t: LocalDateTime) = if (t.year < 2050) of(0x17, t.format(DateTimeFormatter.ofPattern("yyMMddHHmmss'Z'", java.util.Locale.ROOT)).toByteArray()) else of(0x18, t.format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss'Z'", java.util.Locale.ROOT)).toByteArray())
}
