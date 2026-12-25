package io.github.andr3w7911.hitokoma

import android.Manifest.permission.ACCESS_NETWORK_STATE
import android.app.Application
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.stopKoin
import org.robolectric.RobolectricTestRunner

/** ONNX Runtime brings a provider that starts with the app, for its telemetry. `:detection` removes it. */
@RunWith(RobolectricTestRunner::class)
class TelemetryTest {
    @After fun tearDown() = stopKoin()

    @Test fun `nothing of ONNX Runtime starts with the app`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val flags = PackageManager.GET_PROVIDERS or PackageManager.GET_PERMISSIONS
        val installed = app.packageManager.getPackageInfo(app.packageName, flags)
        val providers = installed.providers.orEmpty().map { it.name }
        assertEquals(emptyList<String>(), providers.filter { it.startsWith("ai.onnxruntime") })
        assertFalse(ACCESS_NETWORK_STATE in installed.requestedPermissions!!)
    }
}
