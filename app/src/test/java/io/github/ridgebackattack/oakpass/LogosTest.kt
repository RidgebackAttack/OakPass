package io.github.ridgebackattack.oakpass

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LogosTest {
    @Test
    fun findsIconsInHead() {
        val html = """
            <html><head>
            <link rel="icon" href="/favicon-32.png" sizes="32x32">
            <link rel='apple-touch-icon' href='img/touch.png'>
            <LINK REL="icon" TYPE="image/svg+xml" HREF="/logo.svg">
            <link rel="shortcut icon" href="https://cdn.example.org/fav.ico">
            <link rel="stylesheet" href="/style.css">
            </head><body><link rel="icon" href="/body.png"></body></html>
        """.trimIndent()
        val found = Logos.fromHtml("https://www.example.de/start/".toHttpUrl(), html, manifests = false)
        val urls = found.associate { it.url.toString() to it.size }
        assertEquals(32, urls["https://www.example.de/favicon-32.png"])
        assertEquals(180, urls["https://www.example.de/start/img/touch.png"])
        assertTrue("https://cdn.example.org/fav.ico" in urls)
        assertTrue(urls.keys.none { it.endsWith(".svg") || it.endsWith(".css") || it.endsWith("body.png") })
    }
}
