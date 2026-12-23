package io.github.andr3w7911.hitokoma

import android.app.Application
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import io.github.andr3w7911.hitokoma.data.komga.KomgaApi
import io.github.andr3w7911.hitokoma.data.komga.KomgaException
import io.github.andr3w7911.hitokoma.data.komga.KomgaServer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner

/**
 * That the real app notices a blocked local network, and can ask for it. The other tests replace its HTTP engine, and
 * can't tell when the permission is missing.
 */
@RunWith(RobolectricTestRunner::class)
class LocalNetworkSetupTest {
    @After fun tearDown() = stopKoin()

    @Test fun `the app declares the permission it asks for`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val declared = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions!!
        assertTrue(LOCAL_NETWORK_PERMISSION in declared) // Android never asks for one that isn't.
    }

    @Test fun `the app's own HTTP engine says when the local network is blocked`() {
        val api = GlobalContext.get().get<KomgaApi>()
        assertThrows(KomgaException.LocalNetworkBlocked::class.java) {
            // A private address that no one has, so nothing answers whichever network this runs on.
            runBlocking { api.signIn(KomgaServer("https://[fd00:1234:5678::1]", "key")) }
        }
    }
}
