package io.github.ridgebackattack.oakpass

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WalletLinksTest {
    @Test
    fun recognisesLinks() {
        assertTrue(WalletLinks.isLink(" https://wallet.example.org/p/abc?t=1 "))
        assertFalse(WalletLinks.isLink("http://example.org"))
        assertFalse(WalletLinks.isLink("Mitglied 123456"))
        assertEquals("https://x.de/a?b=1", WalletLinks.extractUrl("Hier deine Karte: https://x.de/a?b=1."))
    }

    @Test
    fun findsRedirectsAndPassLinks() {
        val html = """
            <html><head><meta http-equiv="refresh" content="0; url=/go/next"></head><body>
            <a href="https://pay.google.com/gp/v/save/xyz">Google Wallet</a>
            <a href="/download/card.pkpass?id=7&amp;s=2">Apple Wallet</a>
            <a href="/impressum">Impressum</a>
            <script>var cfg = {"apple":"https:\/\/cdn.example.org\/passes\/123"};</script>
            </body></html>
        """.trimIndent()
        val links = WalletLinks.findLinks("https://club.example.org/wallet/start".toHttpUrl(), html).map { it.toString() }
        assertEquals("https://club.example.org/go/next", links[0])
        assertEquals("https://club.example.org/download/card.pkpass?id=7&s=2", links[1])
        assertTrue("https://cdn.example.org/passes/123" in links)
        assertTrue(links.none { it.contains("google") || it.contains("impressum") })
    }

    @Test
    fun followsScriptRedirect() {
        val html = """<script>window.location.href = "https://pass.example.org/ios/abc";</script>"""
        val links = WalletLinks.findLinks("https://example.org/".toHttpUrl(), html)
        assertEquals("https://pass.example.org/ios/abc", links.first().toString())
    }
}
