package io.github.andr3w7911.hitokoma

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import io.github.andr3w7911.hitokoma.data.komga.LocalNetworkException
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

@SuppressLint("InlinedApi") // Older versions never get as far as asking for it.
const val LOCAL_NETWORK_PERMISSION = Manifest.permission.ACCESS_LOCAL_NETWORK

/** From Android 17, apps need the user's permission to reach other devices on the same network. */
fun Context.mayUseLocalNetwork() = Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN ||
    checkSelfPermission(LOCAL_NETWORK_PERMISSION) == PackageManager.PERMISSION_GRANTED

/**
 * Tells a blocked local network apart from a server that's down, which Android doesn't: both end in a timeout. It still
 * tries, because a private address behind a VPN works without the permission.
 */
class LocalNetworkInterceptor(
    private val isAllowed: () -> Boolean,
    private val lookUp: (host: String) -> List<InetAddress> = { InetAddress.getAllByName(it).asList() },
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val host = chain.request().url.host
        if (isAllowed() || !isLocal(host)) return chain.proceed(chain.request())
        return try {
            chain.withConnectTimeout(CONNECT_SECONDS, TimeUnit.SECONDS).proceed(chain.request())
        } catch (e: SSLException) {
            throw e // Something answered, so it isn't blocked.
        } catch (e: IOException) {
            throw LocalNetworkException(e)
        }
    }

    private fun isLocal(host: String): Boolean {
        // Looking these up already needs the permission.
        if (host.endsWith(".local")) return true
        return try {
            lookUp(host).any { it.isLocal() }
        } catch (_: UnknownHostException) {
            false
        }
    }

    private companion object {
        const val CONNECT_SECONDS = 3
    }
}

private fun InetAddress.isLocal(): Boolean {
    if (isSiteLocalAddress || isLinkLocalAddress) return true
    val first = address[0].toInt() and 0xff
    val second = address[1].toInt() and 0xff
    return when (this) {
        is Inet4Address -> first == 100 && second in 64..127 // 100.64.0.0/10, shared by providers and some VPNs
        is Inet6Address -> first and 0xfe == 0xfc // fc00::/7, IPv6's private addresses
        else -> false
    }
}
