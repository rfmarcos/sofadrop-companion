package com.rfmarcos.sofadrop.companion.wireless

import android.content.Context
import android.os.Build
import android.util.Log
import com.rfmarcos.sofadrop.companion.R
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo
import org.bouncycastle.cert.X509v3CertificateBuilder
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.conscrypt.Conscrypt
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.math.BigInteger
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.nio.charset.StandardCharsets
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.Security
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import java.util.concurrent.TimeUnit
import javax.crypto.AEADBadTagException

object WirelessAdbClient {
    private const val TAG = "SofadropCompanion"
    private const val DEVICE_NAME = "SofadropCompanion"
    private const val TIMEOUT_SECONDS = 8L
    private const val KEY_FILE = "wireless_adb.key"
    private const val PUB_FILE = "wireless_adb.pub"
    private const val CERT_FILE = "wireless_adb.crt"

    private val providerLock = Any()
    @Volatile private var providersReady = false

    fun hasSavedKey(context: Context): Boolean {
        val dir = context.filesDir
        return File(dir, KEY_FILE).isFile && File(dir, CERT_FILE).isFile
    }

    private fun ensureProviders() {
        if (providersReady) return
        synchronized(providerLock) {
            if (providersReady) return
            Security.removeProvider("BC")
            Security.insertProviderAt(BouncyCastleProvider(), 1)
            Security.insertProviderAt(Conscrypt.newProvider(), 2)
            providersReady = true
        }
    }

    fun pair(context: Context, localIp: String?, port: Int, code: String): Result<Unit> {
        ensureProviders()
        val hosts = candidateHosts(localIp)
        var lastError: Throwable? = null
        for (h in hosts) {
            var manager: CompanionAdbManager? = null
            try {
                manager = CompanionAdbManager(context).apply {
                    setTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                }
                val ok = manager.pair(h, port, code)
                if (ok) {
                    Log.i(TAG, "Wireless pair succeeded via $h:$port")
                    return Result.success(Unit)
                }
                lastError = IOException("Pairing returned false for $h:$port")
            } catch (t: Throwable) {
                Log.w(TAG, "Wireless pair failed via $h:$port", t)
                lastError = t
                if (!isReachabilityError(t)) break
            } finally {
                runCatching { manager?.close() }
            }
        }
        return Result.failure(IOException(friendlyError(context, lastError, isPair = true, port = port), lastError))
    }

    fun execCommands(
        context: Context,
        localIp: String?,
        port: Int,
        commands: List<String>,
    ): Result<List<String>> {
        ensureProviders()
        val hosts = candidateHosts(localIp)
        var lastError: Throwable? = null
        for (h in hosts) {
            var manager: CompanionAdbManager? = null
            try {
                manager = CompanionAdbManager(context).apply {
                    setTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                }
                if (!manager.connect(h, port) || !manager.isConnected) {
                    throw IOException("Connect failed for $h:$port")
                }
                val outputs = commands.map { cmd -> runShell(manager, cmd) }
                Log.i(TAG, "Wireless exec succeeded via $h:$port")
                return Result.success(outputs)
            } catch (t: Throwable) {
                Log.w(TAG, "Wireless exec failed via $h:$port", t)
                lastError = t
                if (!isReachabilityError(t)) break
            } finally {
                runCatching { manager?.close() }
            }
        }
        return Result.failure(IOException(friendlyError(context, lastError, isPair = false, port = port), lastError))
    }

    private fun isReachabilityError(t: Throwable): Boolean {
        var cur: Throwable? = t
        var depth = 0
        while (cur != null && depth < 12) {
            if (cur is ConnectException || cur is UnknownHostException || cur is NoRouteToHostException) {
                return true
            }
            cur = cur.cause
            depth++
        }
        return false
    }

    private fun friendlyError(context: Context, error: Throwable?, isPair: Boolean, port: Int): String {
        val chain = generateSequence(error) { it.cause }.take(10).toList()
        if (chain.any { it is ConnectException || it is NoRouteToHostException }) {
            return context.getString(R.string.qr_err_port_closed, port)
        }
        if (chain.any { it is SocketTimeoutException }) {
            return context.getString(R.string.qr_err_timeout, port)
        }
        val detail = error?.message?.takeIf { it.isNotBlank() } ?: error?.javaClass?.simpleName ?: "error"
        if (isPair && (chain.any { it is AEADBadTagException || it is SocketException } ||
                detail.contains("reset", ignoreCase = true) ||
                detail.contains("Exchanging", ignoreCase = true))
        ) {
            return context.getString(R.string.qr_err_bad_code_or_closed, detail)
        }
        return detail
    }

    private fun runShell(manager: AbsAdbConnectionManager, command: String): String {
        val sb = StringBuilder()
        manager.openStream("shell:$command").use { stream ->
            stream.openInputStream().use { input ->
                val buf = ByteArray(1024)
                try {
                    while (true) {
                        val n = input.read(buf)
                        if (n == -1) break
                        sb.append(String(buf, 0, n, StandardCharsets.UTF_8))
                    }
                } catch (e: IOException) {
                    if (e.message != "Stream closed.") throw e
                }
            }
        }
        return sb.toString().trim()
    }

    private fun candidateHosts(localIp: String?): List<String> {
        val clean = localIp?.trim()?.takeIf { it.isNotEmpty() && it != "127.0.0.1" }
        return if (clean != null) listOf("127.0.0.1", clean) else listOf("127.0.0.1")
    }

    private class CompanionAdbManager(context: Context) : AbsAdbConnectionManager() {
        private val privKey: PrivateKey
        private val cert: X509Certificate

        init {
            setApi(Build.VERSION.SDK_INT)
            val dir = context.filesDir
            val keyFile = File(dir, KEY_FILE)
            val pubFile = File(dir, PUB_FILE)
            val certFile = File(dir, CERT_FILE)

            val loaded = runCatching {
                if (!keyFile.isFile || !certFile.isFile) return@runCatching null
                val kf = KeyFactory.getInstance("RSA")
                val k = kf.generatePrivate(PKCS8EncodedKeySpec(keyFile.readBytes()))
                val cf = CertificateFactory.getInstance("X.509")
                val c = cf.generateCertificate(ByteArrayInputStream(certFile.readBytes())) as X509Certificate
                k to c
            }.onFailure {
                Log.e(TAG, "Failed to load persisted wireless ADB key", it)
            }.getOrNull()

            if (loaded != null) {
                privKey = loaded.first
                cert = loaded.second
            } else {
                val kp = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
                val generatedCert = buildSelfSignedCert(kp)
                keyFile.writeBytes(kp.private.encoded)
                pubFile.writeBytes(kp.public.encoded)
                certFile.writeBytes(generatedCert.encoded)
                privKey = kp.private
                cert = generatedCert
            }
        }

        private fun buildSelfSignedCert(kp: KeyPair): X509Certificate {
            val now = System.currentTimeMillis()
            val issuer = X500Name("CN=$DEVICE_NAME")
            val builder = X509v3CertificateBuilder(
                issuer,
                BigInteger.valueOf(now),
                Date(now - 24L * 60 * 60 * 1000),
                Date(now + 10L * 365 * 24 * 60 * 60 * 1000),
                issuer,
                SubjectPublicKeyInfo.getInstance(kp.public.encoded),
            )
            val signer = JcaContentSignerBuilder("SHA256withRSA")
                .setProvider("BC")
                .build(kp.private)
            return JcaX509CertificateConverter()
                .setProvider("BC")
                .getCertificate(builder.build(signer))
        }

        override fun getPrivateKey(): PrivateKey = privKey

        override fun getCertificate(): Certificate = cert

        override fun getDeviceName(): String = DEVICE_NAME
    }
}
