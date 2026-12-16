package app.lifeos.notify

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationPolicyTest {
    @Test fun allowlistAndVisibilityAreRequired() {
        assertFalse(NotificationPolicy.accepts("sample.work", "Deadline Friday", emptySet(), false))
        assertFalse(NotificationPolicy.accepts("sample.work", "Deadline Friday", setOf("sample.work"), true))
        assertTrue(NotificationPolicy.accepts("sample.work", "Deadline Friday", setOf("sample.work"), false))
    }

    @Test fun excludesFinancialAndAuthenticationContentBeforeSaving() {
        val pkg = "sample.inbox"
        listOf("Your OTP is 837299", "Use verification code 2941", "Your card has been debited",
            "A sign-in was requested", "Reset your password", "Confirm with code 2992").forEach {
            assertFalse(it, NotificationPolicy.accepts(pkg, it, setOf(pkg), false))
        }
        assertFalse(NotificationPolicy.accepts("sample.bank", "New message", setOf("sample.bank"), false))
    }
}
