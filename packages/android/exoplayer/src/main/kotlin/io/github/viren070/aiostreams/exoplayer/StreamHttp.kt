package io.github.viren070.aiostreams.exoplayer

import android.content.Context
import android.net.Uri
import android.util.LruCache
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.okhttp.OkHttpDataSource
import io.github.viren070.aiostreams.logs.AppLog
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.Proxy
import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/** Keep Media3's transport unless the platform could not build a certificate path. */
@androidx.annotation.OptIn(UnstableApi::class)
internal class StreamHttp(context: Context, private val timeout: Int = 8000) : DataSource.Factory {
    private val standard = DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true).setReadTimeoutMs(timeout)
    private val assets = context.applicationContext.assets
    private val fallback by lazy {
        val trust = StreamIssuers(assets.open("arc-mozilla.pem").use {
            CertificateFactory.getInstance("X.509").generateCertificates(it)
        })
        val tls = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }
        OkHttpDataSource.Factory(OkHttpClient.Builder()
            .sslSocketFactory(tls.socketFactory, trust)
            .readTimeout(timeout.toLong(), TimeUnit.MILLISECONDS)
            .build())
    }
    @Volatile private var headers = emptyMap<String, String>()
    private val repaired = LruCache<String, Boolean>(32)

    fun setDefaultRequestProperties(values: Map<String, String>) {
        headers = values
        standard.setDefaultRequestProperties(values)
    }

    override fun createDataSource(): DataSource = object : DataSource {
        private val primary = standard.createDataSource()
        private var source: DataSource = primary
        private val listeners = mutableListOf<TransferListener>()
        override fun addTransferListener(listener: TransferListener) {
            listeners.add(listener)
            primary.addTransferListener(listener)
            if (source !== primary) source.addTransferListener(listener)
        }
        override fun open(dataSpec: DataSpec): Long {
            val host = dataSpec.uri.host
            if (host == null || dataSpec.httpMethod != DataSpec.HTTP_METHOD_GET) return source.open(dataSpec)
            if (repaired.get(host) != true) {
                try {
                    return source.open(dataSpec)
                } catch (e: IOException) {
                    if (generateSequence<Throwable>(e) { it.cause }.none { it is CertificateException }) throw e
                    source.close()
                }
            }
            source = fallback.createDataSource().also { next ->
                headers.forEach { (key, value) -> next.setRequestProperty(key, value) }
                listeners.forEach(next::addTransferListener)
            }
            val length = source.open(dataSpec)
            source.uri?.host?.let { repaired.put(it, true) }
            return length
        }
        override fun getUri(): Uri? = source.uri
        override fun getResponseHeaders() = source.responseHeaders
        override fun read(buffer: ByteArray, offset: Int, length: Int) = source.read(buffer, offset, length)
        override fun close() {
            try { source.close() } finally { source = primary }
        }
    }
}

/** Only Mozilla roots are anchors. An AIA reply is untrusted input, never a root. */
private class StreamIssuers(roots: Collection<java.security.cert.Certificate>) : X509TrustManager {
    private val validator = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply {
        init(KeyStore.getInstance(KeyStore.getDefaultType()).apply {
            load(null, null)
            roots.forEachIndexed { index, cert -> setCertificateEntry(index.toString(), cert) }
        })
    }.trustManagers.filterIsInstance<X509TrustManager>().single()

    override fun getAcceptedIssuers() = validator.acceptedIssuers
    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) =
        validator.checkClientTrusted(chain, authType)

    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
        try {
            validator.checkServerTrusted(chain, authType)
        } catch (failure: CertificateException) {
            val last = chain.lastOrNull() ?: throw failure
            chain.forEach { it.checkValidity() }
            val url = issuerUrl(last) ?: throw failure
            val cached = issuers.get(url)
            val issuer = cached ?: download(url) ?: throw failure
            validator.checkServerTrusted(chain + issuer, authType)
            issuers.put(url, issuer)
            AppLog.i("stream-tls", if (cached == null) "verified AIA chain" else "verified cached chain")
        }
    }

    companion object {
        private val issuers = LruCache<String, X509Certificate>(32)
        // id-ad-caIssuers followed by a uniformResourceIdentifier (context tag 6).
        private val marker = byteArrayOf(6, 8, 43, 6, 1, 5, 5, 7, 48, 2, 0x86.toByte())
        private fun issuerUrl(cert: X509Certificate): String? {
            val der = cert.getExtensionValue("1.3.6.1.5.5.7.1.1") ?: return null
            val start = (0 until der.size - marker.size).firstOrNull { i ->
                marker.indices.all { der[i + it] == marker[it] }
            } ?: return null
            var pos = start + marker.size
            var len = der[pos++].toInt() and 255
            if (len >= 128) {
                val count = len - 128
                if (count !in 1..2 || pos + count > der.size) return null
                len = 0
                repeat(count) { len = len * 256 + (der[pos++].toInt() and 255) }
            }
            if (len !in 1..1024 || pos + len > der.size) return null
            return String(der, pos, len, Charsets.US_ASCII)
        }

        // Separate client: no stream credentials, redirects, proxy or private network destinations.
        private val caClient by lazy {
            OkHttpClient.Builder().proxy(Proxy.NO_PROXY).followRedirects(false)
                .callTimeout(4, TimeUnit.SECONDS).retryOnConnectionFailure(false)
                .dns(object : okhttp3.Dns {
                    override fun lookup(hostname: String) = InetAddress.getAllByName(hostname).filter {
                        it is Inet4Address && !it.isSiteLocalAddress && !it.isLinkLocalAddress &&
                            !it.isLoopbackAddress && !it.isMulticastAddress && !it.isAnyLocalAddress &&
                            (it.address[0].toInt() and 255) in 1..223 &&
                            !(it.address[0].toInt() == 100 && (it.address[1].toInt() and 255) in 64..127)
                    }
                }).build()
        }
        private fun download(value: String): X509Certificate? = runCatching {
            val url = value.toHttpUrlOrNull() ?: return null
            if (url.port !in listOf(80, 443) || url.username.isNotEmpty() || url.password.isNotEmpty() ||
                url.host.matches(Regex("[0-9.]+")) || ':' in url.host) return null
            caClient.newCall(Request.Builder().url(url).build()).execute().use { response ->
                if (!response.isSuccessful || response.body.source().request(65537)) return null
                CertificateFactory.getInstance("X.509").generateCertificate(response.body.byteStream()) as X509Certificate
            }
        }.getOrNull()
    }
}
