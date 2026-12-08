package jp.xiaqui.artifact

import android.app.Activity
import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Synthetic installer results. Physical device acceptance exercises the stock installer UI. */
@RunWith(AndroidJUnit4::class)
class InstallLaunchTest {
    private val target = ApkInfo("example.app", "Example", "1.2", 12, "certificate")

    @Test fun activityResultMustBeSuccessfulAndBelongToThisAttempt() {
        val attempt = InstallAttempt("saved.apk", 101, target)
        assertNull(attempt.takeLaunchTarget(true))
        assertFalse(attempt.activityResult(102, true))
        assertTrue(attempt.activityResult(101, InstallerResult(Activity.RESULT_OK, null).succeeded))
        assertNull(attempt.takeLaunchTarget(false))
        assertEquals(target, attempt.takeLaunchTarget(true))
        assertFalse(attempt.activityResult(101, true))
        assertNull(attempt.takeLaunchTarget(true))

        val newAttempt = InstallAttempt("saved.apk", 102, target)
        assertFalse(newAttempt.activityResult(101, true))
        assertFalse(newAttempt.activityResult(102, true, "example.other"))
        assertNull(newAttempt.takeLaunchTarget(true))
    }

    @Test fun cancelledOrConflictingStatusDoesNotUseAlreadyInstalledVersionAsSuccess() {
        val failure = Intent().putExtra("android.intent.extra.INSTALL_RESULT", -7)
        val successStatus = Intent().putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_SUCCESS)
        val pendingStatus = Intent().putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION)
        val failedStatus = Intent().putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE_STORAGE)
        assertTrue(InstallerResult(Activity.RESULT_OK, successStatus).succeeded)
        for (success in listOf(0, 1)) {
            val result = Intent().putExtra("android.intent.extra.INSTALL_RESULT", success)
            assertTrue(InstallerResult(Activity.RESULT_OK, result).succeeded)
            assertFalse(InstallerResult(Activity.RESULT_FIRST_USER, result).succeeded)
        }
        assertFalse(InstallerResult(Activity.RESULT_OK, failure).succeeded)
        assertFalse(InstallerResult(Activity.RESULT_OK, pendingStatus).succeeded)
        assertFalse(InstallerResult(Activity.RESULT_OK, failedStatus).succeeded)
        for (data in listOf(null, failure, successStatus)) {
            val attempt = InstallAttempt("saved.apk", 101, target)
            val result = InstallerResult(Activity.RESULT_CANCELED, data)
            assertFalse(attempt.activityResult(101, result.succeeded))
            assertTrue(target.matchesInstalled(target))
            assertNull(attempt.takeLaunchTarget(true))
        }
    }

    @Test fun sessionSuccessAndForegroundCanArriveInEitherOrder() {
        for (successBeforeReturn in listOf(false, true)) {
            val attempt = InstallAttempt("saved.apk").apply { staged = StagedInstall(17, target) }
            assertFalse(attempt.sessionResult(17, PackageInstaller.STATUS_PENDING_USER_ACTION, null))
            assertNull(attempt.takeLaunchTarget(true))
            attempt.updateForeground(false)
            assertFalse(attempt.sessionResult(18, PackageInstaller.STATUS_SUCCESS, target.pkg))
            assertNull(attempt.takeLaunchTarget(!successBeforeReturn))
            assertTrue(attempt.sessionResult(17, PackageInstaller.STATUS_SUCCESS, target.pkg))
            assertFalse(attempt.sessionResult(17, PackageInstaller.STATUS_SUCCESS, target.pkg))
            if (successBeforeReturn) assertNull(attempt.takeLaunchTarget(false))
            assertEquals(target, attempt.takeLaunchTarget(true))
            assertNull(attempt.takeLaunchTarget(true))
        }
    }

    @Test fun sessionCanRequestUserActionAfterTheOriginLeavesTheForeground() {
        val attempt = InstallAttempt("saved.apk").apply { staged = StagedInstall(17, target) }
        attempt.updateForeground(false)
        attempt.sessionResult(17, PackageInstaller.STATUS_PENDING_USER_ACTION, null)
        assertTrue(attempt.sessionResult(17, PackageInstaller.STATUS_SUCCESS, target.pkg))
        assertNull(attempt.takeLaunchTarget(false))
        assertEquals(target, attempt.takeLaunchTarget(true))
    }

    @Test fun sessionFailureOrWrongPackageDoesNotOfferLaunch() {
        for ((status, pkg) in listOf(
            PackageInstaller.STATUS_FAILURE_ABORTED to target.pkg,
            PackageInstaller.STATUS_SUCCESS to "example.other"
        )) {
            val attempt = InstallAttempt("saved.apk").apply { staged = StagedInstall(17, target) }
            attempt.sessionResult(17, PackageInstaller.STATUS_PENDING_USER_ACTION, null)
            attempt.updateForeground(false)
            assertFalse(attempt.sessionResult(17, status, pkg))
            assertFalse(attempt.sessionResult(17, PackageInstaller.STATUS_SUCCESS, target.pkg))
            assertNull(attempt.takeLaunchTarget(true))
        }
    }

    @Test fun launchIntentRequiresMatchingInstalledVersionAndSigner() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val installed = Installation.describe(context, File(context.applicationInfo.sourceDir))
        assertEquals(installed.pkg, installed.launchIntent(context)?.component?.packageName)
        assertNull(installed.copy(code = installed.code + 1).launchIntent(context))
        assertNull(installed.copy(signer = "").launchIntent(context))
        assertNull(installed.copy(signer = "different").launchIntent(context))
        assertNull(installed.copy(pkg = "example.uninstalled").launchIntent(context))

        val tests = InstrumentationRegistry.getInstrumentation().context
        val withoutLauncher = Installation.describe(tests, File(tests.applicationInfo.sourceDir))
        assertTrue(withoutLauncher.matchesInstalled(Installation.installed(context, withoutLauncher.pkg)))
        assertNull(withoutLauncher.launchIntent(context))
    }
}
