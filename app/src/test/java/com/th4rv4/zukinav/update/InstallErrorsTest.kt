package com.th4rv4.zukinav.update

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InstallErrorsTest {
    @Test fun differentKeyNeedsAReinstall() {
        val s = InstallErrors.explain(InstallErrors.CONFLICT, "INSTALL_FAILED_UPDATE_INCOMPATIBLE: signatures do not match")
        assertTrue("different key" in s && "backup" in s)
    }

    @Test fun newerTestBuildNeedsAReinstall() {
        val s = InstallErrors.explain(4, "INSTALL_FAILED_VERSION_DOWNGRADE: Downgrade detected")
        assertTrue("test build" in s && "backup" in s)
    }

    @Test fun cancelledOrBlockedOnlyNeedsAnotherTry() {
        for (s in listOf(
            InstallErrors.explain(InstallErrors.ABORTED, "User rejected permissions"),
            InstallErrors.explain(InstallErrors.ABORTED, "INSTALL_FAILED_VERIFICATION_FAILURE"),
            InstallErrors.explain(InstallErrors.BLOCKED, null),
        )) {
            assertFalse("uninstall" in s)
            assertTrue("ry again" in s)
        }
    }

    @Test fun anythingElseSaysWhatAndroidSaid() {
        assertTrue("INSTALL_FAILED_X" in InstallErrors.explain(1, "INSTALL_FAILED_X"))
    }
}
