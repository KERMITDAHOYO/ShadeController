package com.example.solarshadecontroller

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.security.NetworkSecurityPolicy
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Checks the installed application's real Android policy without sending network requests. */
@RunWith(AndroidJUnit4::class)
class NetworkPolicyTest {
    @Test
    fun cleartextIsAllowedOnlyForTheLocalControllerAddress() {
        val policy = NetworkSecurityPolicy.getInstance()
        assertTrue(policy.isCleartextTrafficPermitted("192.168.4.1"))
        assertFalse(policy.isCleartextTrafficPermitted("192.168.4.2"))
        assertFalse(policy.isCleartextTrafficPermitted("example.com"))
        assertFalse(policy.isCleartextTrafficPermitted())
    }

    @Test
    fun manifestDeclaresInternetAndCurrentSdkLocalNetworkAccess() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val info = if (Build.VERSION.SDK_INT >= 33) {
            context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()))
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        }
        val permissions = info.requestedPermissions?.toSet().orEmpty()
        assertTrue(Manifest.permission.INTERNET in permissions)
        assertTrue("android.permission.ACCESS_LOCAL_NETWORK" in permissions)
    }
}
