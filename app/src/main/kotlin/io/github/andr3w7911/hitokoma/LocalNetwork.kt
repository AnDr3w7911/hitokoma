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
import java.net.ConnectException
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketException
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
 *
 * What counts as local is on https://developer.android.com/privacy-and-security/local-network-definition.
 */
class LocalNetworkInterceptor(
    private val isAllowed: () -> Boolean,
    private val lookUp: (host: String) -> List<InetAddress> = { InetAddress.getAllByName(it).asList() },
    private val ownNetworks: () -> List<NetworkPrefix> = ::connectedNetworks,
) : Interceptor {
    /** Has to be added as a network interceptor. Those only run once there's a connection. */
    val noteConnection = Interceptor { chain ->
        chain.request().tag(Attempt::class.java)?.connected = true
        chain.proceed(chain.request())
    }

    private class Attempt {
        @Volatile
        var connected = false
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val host = chain.request().url.host
        if (isAllowed() || !isLocal(host)) return chain.proceed(chain.request())
        val attempt = Attempt()
        val request = chain.request().newBuilder().tag(Attempt::class.java, attempt).build()
        return try {
            chain.withConnectTimeout(CONNECT_SECONDS, TimeUnit.SECONDS).proceed(request)
        } catch (e: SSLException) {
            throw e // Something answered, so it isn't blocked.
        } catch (e: IOException) {
            throw if (attempt.connected || e.isRefusal()) e else LocalNetworkException(e)
        }
    }

    private fun isLocal(host: String): Boolean {
        // Looking these up already needs the permission.
        if (host.endsWith(".local")) return true
        return try {
            lookUp(host).any { address -> address.isPrivate() || address is Inet6Address && ownNetworks().any { address in it } }
        } catch (_: UnknownHostException) {
            false
        }
    }

    private companion object {
        const val CONNECT_SECONDS = 3
    }
}

/** The server's computer answered, only not on this port. */
private fun IOException.isRefusal() = generateSequence<Throwable>(this) { it.cause }.take(10)
    .any { it is ConnectException && "refused" in it.message.orEmpty() }

/** The addresses that share the first [length] bits of [address]. */
class NetworkPrefix(private val address: InetAddress, private val length: Int) {
    operator fun contains(other: InetAddress): Boolean {
        val own = address.address
        val others = other.address
        return own.size == others.size && (0 until length).all { bit ->
            val mask = 0x80 shr bit % 8
            own[bit / 8].toInt() and mask == others[bit / 8].toInt() and mask
        }
    }
}

/**
 * The networks this phone is on. With IPv6, a server at home can have a public address, and only sharing a network with it
 * shows that it's local.
 */
private fun connectedNetworks(): List<NetworkPrefix> = try {
    NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        .filter { it.isUp && !it.isLoopback && !it.isPointToPoint } // VPNs are point-to-point, and don't count as local.
        .flatMap { it.interfaceAddresses }
        .map { NetworkPrefix(it.address, it.networkPrefixLength.toInt()) }
} catch (_: SocketException) {
    emptyList()
}

private fun InetAddress.isPrivate(): Boolean {
    if (isSiteLocalAddress || isLinkLocalAddress) return true
    val first = address[0].toInt() and 0xff
    val second = address[1].toInt() and 0xff
    return when (this) {
        is Inet4Address -> first == 100 && second in 64..127 // 100.64.0.0/10, shared by providers and some VPNs
        is Inet6Address -> first and 0xfe == 0xfc // fc00::/7, IPv6's private addresses
        else -> false
    }
}
