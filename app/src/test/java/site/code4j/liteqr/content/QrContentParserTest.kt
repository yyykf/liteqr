package site.code4j.liteqr.content

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QrContentParserTest {

    @Test
    fun `parses valid uppercase and lowercase FIDO URIs`() {
        val upper = QrContentParser.parse("FIDO:/40054118237601958642")
        assertTrue(upper is QrContent.Fido)
        upper as QrContent.Fido
        assertEquals("FIDO:/40054118237601958642", upper.canonicalUpperUri)
        assertEquals("fido:/40054118237601958642", upper.fallbackLowerUri)

        val lower = QrContentParser.parse("fido:/008356422814271102")
        assertTrue(lower is QrContent.Fido)
        lower as QrContent.Fido
        assertEquals("FIDO:/008356422814271102", lower.canonicalUpperUri)
        assertEquals("fido:/008356422814271102", lower.fallbackLowerUri)
    }

    @Test
    fun `rejects malformed FIDO URIs into plain text`() {
        val malformed = listOf(
            "FIDO://123456",
            "FIDO:/",
            "FIDO:/12345?foo=bar",
            "FIDO:/12345#frag",
            "FIDO:/1234abc",
            "FIDO:/${"1".repeat(600)}",
        )
        for (input in malformed) {
            assertTrue("Expected PlainText for $input", QrContentParser.parse(input) is QrContent.PlainText)
        }
    }

    @Test
    fun `parses HTTPS URL and extracts host cleanly`() {
        val result = QrContentParser.parse("https://accounts.google.com/o/oauth2/v2/auth?client_id=123")
        assertTrue(result is QrContent.WebUrl)
        result as QrContent.WebUrl
        assertEquals("accounts.google.com", result.asciiHost)
        assertEquals("accounts.google.com", result.displayHostWithPort)
        assertFalse(result.hasUserInfo)
        assertFalse(result.isHttpUnencrypted)
        assertFalse(result.isIpHost)
        assertFalse(result.isIdn)
    }

    @Test
    fun `detects userinfo spoofing, HTTP unencrypted, IPv4, IPv6, and IDN punycode`() {
        val spoofed = QrContentParser.parse("https://accounts.google.com@evil.example/login") as QrContent.WebUrl
        assertTrue(spoofed.hasUserInfo)
        assertEquals("evil.example", spoofed.asciiHost)

        val unencrypted = QrContentParser.parse("http://192.168.1.1:8080/admin") as QrContent.WebUrl
        assertTrue(unencrypted.isHttpUnencrypted)
        assertTrue(unencrypted.isIpHost)
        assertEquals("192.168.1.1:8080", unencrypted.displayHostWithPort)

        val ipv6 = QrContentParser.parse("https://[2001:db8::1]:8443/status") as QrContent.WebUrl
        assertTrue(ipv6.isIpHost)
        assertEquals("[2001:db8::1]:8443", ipv6.displayHostWithPort)

        val idn = QrContentParser.parse("https://中文.测试/path") as QrContent.WebUrl
        assertTrue(idn.isIdn)
        assertTrue(idn.asciiHost.contains("xn--"))
        assertEquals("中文.测试", idn.unicodeHost)
    }

    @Test
    fun `rejects fullwidth delimiter spoofing, backslash confusion, multiple colons, and invalid IPv6`() {
        val deceptiveInputs = listOf(
            "https://evil.com\uFF0Faccounts.google.com", // Fullwidth solidus ／
            "https://accounts.google.com\uFF20evil.com", // Fullwidth @ ＠
            "https://google.com\uFF3C@evil.com/", // Fullwidth backslash ＼
            "https://evil.com\uFF1Ffoo=bar", // Fullwidth ? ？
            "https://evil.com\uFF03frag", // Fullwidth # ＃
            "https://google.com\\@evil.com/",
            "https://evil.com:80:443/path",
            "https://[not-an-ipv6]/path",
            "https://example.com/\nfoo",
        )
        for (input in deceptiveInputs) {
            assertTrue("Expected PlainText for deceptive URL $input", QrContentParser.parse(input) is QrContent.PlainText)
        }
    }

    @Test
    fun `blocks all 5 dangerous schemes`() {
        val dangerousInputs = listOf(
            "file:///etc/passwd" to "file",
            "content://com.android.contacts/data" to "content",
            "javascript:alert(1)" to "javascript",
            "data:text/html,<script>alert(1)</script>" to "data",
            "intent://scan/#Intent;scheme=zxing;end" to "intent",
        )
        for ((input, expectedScheme) in dangerousInputs) {
            val parsed = QrContentParser.parse(input)
            assertTrue("Expected Dangerous for $input", parsed is QrContent.Dangerous)
            assertEquals(expectedScheme, (parsed as QrContent.Dangerous).scheme)
        }
    }

    @Test
    fun `parses valid OTP, real-world OTP with unencoded spaces and plus, and migration URIs`() {
        val totp = QrContentParser.parse(
            "otpauth://totp/GitHub:alice@example.com?secret=JBSWY3DPEHPK3PXP&issuer=GitHub&digits=6&period=30",
        )
        assertTrue(totp is QrContent.Otp)
        totp as QrContent.Otp
        assertFalse(totp.isMigration)
        assertEquals("GitHub", totp.issuer)
        assertEquals("alice@example.com", totp.account)
        assertEquals("JBSWY3DPEHPK3PXP", totp.secret)
        assertEquals("totp", totp.otpType)
        assertEquals(6, totp.digits)
        assertEquals(30, totp.period)

        // Real-world services often emit unencoded spaces and '+' in otpauth labels/issuers
        val withSpaces = QrContentParser.parse(
            "otpauth://totp/My Service:alice+work@example.com?secret=JBSWY3DPEHPK3PXP&issuer=My Service",
        )
        assertTrue("OTP with unencoded spaces must stay QrContent.Otp, never AppLink", withSpaces is QrContent.Otp)
        withSpaces as QrContent.Otp
        assertEquals("My Service", withSpaces.issuer)
        assertEquals("alice+work@example.com", withSpaces.account)
        assertEquals("JBSWY3DPEHPK3PXP", withSpaces.secret)

        val migration = QrContentParser.parse("otpauth-migration://offline?data=abc123")
        assertTrue(migration is QrContent.Otp)
        assertTrue((migration as QrContent.Otp).isMigration)

        // Missing secret falls back to AppLink per UI spec §5.4.3
        val noSecret = QrContentParser.parse("otpauth://totp/GitHub:alice@example.com?issuer=GitHub")
        assertTrue(noSecret is QrContent.AppLink)
    }

    @Test
    fun `parses Wi-Fi QR with escaped characters and open networks`() {
        val secured = QrContentParser.parse("""WIFI:T:WPA;S:My\:Home\;Net;P:pa\\ss\;123;H:true;;""")
        assertTrue(secured is QrContent.Wifi)
        secured as QrContent.Wifi
        assertEquals("My:Home;Net", secured.ssid)
        assertEquals("""pa\ss;123""", secured.password)
        assertEquals(QrContent.WifiSecurity.WPA, secured.security)
        assertTrue(secured.isHidden)
        assertFalse(secured.isOpen)

        val open = QrContentParser.parse("WIFI:T:nopass;S:CoffeeShop;;") as QrContent.Wifi
        assertEquals("CoffeeShop", open.ssid)
        assertNull(open.password)
        assertTrue(open.isOpen)

        // Missing SSID falls back to PlainText
        assertTrue(QrContentParser.parse("WIFI:T:WPA;P:12345678;;") is QrContent.PlainText)
    }

    @Test
    fun `parses common and custom app links while keeping bare domains as plain text`() {
        val tel = QrContentParser.parse("tel:+8613800138000") as QrContent.AppLink
        assertEquals(QrContent.AppLinkKind.TEL, tel.kind)
        assertEquals("+8613800138000", tel.targetLabel)

        val mail = QrContentParser.parse("mailto:alice+qr@example.com?subject=hello") as QrContent.AppLink
        assertEquals(QrContent.AppLinkKind.MAILTO, mail.kind)
        assertEquals("alice+qr@example.com", mail.targetLabel)

        val geo = QrContentParser.parse("geo:37.7749,-122.4194?q=SF") as QrContent.AppLink
        assertEquals(QrContent.AppLinkKind.GEO, geo.kind)
        assertEquals("37.7749,-122.4194", geo.targetLabel)

        val weixin = QrContentParser.parse("weixin://dl/business/?t=abc") as QrContent.AppLink
        assertEquals(QrContent.AppLinkKind.GENERIC, weixin.kind)
        assertEquals("weixin", weixin.scheme)
        assertEquals("weixin", weixin.targetLabel)

        // Bare domain without scheme stays PlainText per UI spec §5.4.7
        assertTrue(QrContentParser.parse("www.example.com") is QrContent.PlainText)
    }
}
