package org.phonemesh.app

import org.junit.Assert.assertEquals
import org.junit.Test

/** Pin the version Android actually packages for this release (0.1.3; code 5 after the phone-session fixes). */
class Version013Test {
    @Test fun releaseVersionCodeIsFive() = assertEquals(5, BuildConfig.VERSION_CODE)
    @Test fun releaseVersionNameIs013() = assertEquals("0.1.3", BuildConfig.VERSION_NAME)
}
