package app.lifeos.notify

import app.lifeos.capture.CaptureIntelligence

object NotificationPolicy {
    private val sensitivePackage = Regex(
        """bank|(?:^|[._-])(?:auth|wallet|pay|finance|password|otp|broker)(?:[._-]|$)|authenticator|password|bitwarden|lastpass|paytm|phonepe|gpay""",
        RegexOption.IGNORE_CASE
    )
    private val sensitiveText = Regex(
        """\b(?:otp|2fa|mfa|pin|passcode|password|passkey|verification code|security code|one[- ]time|sign[- ]in|log[- ]in|authenticate|account number|credit card|debit card|wallet balance|transaction|banking|bank account|credited|debited|cvv|upi)\b""",
        RegexOption.IGNORE_CASE
    )
    private val code = Regex("""\b(?:\d[\s-]?){4,8}\b""")
    private val ambiguousCode = Regex("""\b(?:confirm|verify|verification|code|expires?)\b""", RegexOption.IGNORE_CASE)

    fun accepts(packageName: String, text: String, allowlist: Set<String>, secret: Boolean): Boolean {
        if (secret || packageName !in allowlist || sensitivePackage.containsMatchIn(packageName)) return false
        return !sensitive(text)
    }

    fun sensitive(text: String): Boolean =
        sensitiveText.containsMatchIn(text) || (ambiguousCode.containsMatchIn(text) && code.containsMatchIn(text))

    fun important(text: String): Boolean =
        CaptureIntelligence.inspect(text).action != null ||
            Regex("""\b(?:urgent|deadline|missed call|reschedul\w*|cancelled|overdue|reminder)\b""", RegexOption.IGNORE_CASE)
                .containsMatchIn(text)
}
