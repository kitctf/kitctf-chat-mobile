package com.example.mattermost

import android.Manifest
import android.content.pm.PackageManager
import androidx.test.filters.MediumTest
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Test

@MediumTest
class InstalledAppTest {
    @Suppress("DEPRECATION")
    @Test
    fun appDoesNotRequestPermissionToInstallApks() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val app = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        assertFalse(Manifest.permission.REQUEST_INSTALL_PACKAGES in app.requestedPermissions.orEmpty())
    }
}
