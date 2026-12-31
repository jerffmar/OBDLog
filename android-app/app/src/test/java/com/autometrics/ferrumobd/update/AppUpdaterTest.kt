package com.autometrics.ferrumobd.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {
    @Test
    fun detectsUpdateByVersionCodeAndSha() {
        val newer = RemoteApkInfo(versionCode = 3, versionName = "0.3.0", builtAt = null, sha = "abc1234")
        val older = RemoteApkInfo(versionCode = 1, versionName = "0.1.0", builtAt = null, sha = "abc1234")
        val sameDiffSha = RemoteApkInfo(versionCode = 2, versionName = "0.2.0", builtAt = null, sha = "def5678")
        val sameSameSha = RemoteApkInfo(versionCode = 2, versionName = "0.2.0", builtAt = null, sha = "abc1234")

        assertTrue(AppUpdater.isUpdateAvailable(2, "abc1234", newer))
        assertFalse(AppUpdater.isUpdateAvailable(2, "abc1234", older))
        assertTrue(AppUpdater.isUpdateAvailable(2, "abc1234", sameDiffSha))
        assertFalse(AppUpdater.isUpdateAvailable(2, "abc1234", sameSameSha))
        assertFalse(AppUpdater.isUpdateAvailable(2, "abc1234", null))
    }
}
