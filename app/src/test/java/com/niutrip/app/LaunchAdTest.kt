package com.niutrip.app

import org.junit.Assert.*
import org.junit.Test
import java.net.URI

class LaunchAdTest {
    private val base = "https://example.org/api/"
    private val path = "ios/launch/assets/1/01234567-1234-1234-1234-123456789abc/index.html"
    private fun ad(url: String, duration: Int = 4, pkg: Boolean = true) =
        LaunchAd.parse("""{"mode":"web","url":"$url","duration":$duration,"package":$pkg}""", base)

    @Test fun defaultsToLogo() {
        for (data in listOf("", "404", """{"mode":"logo","duration":1}"""))
            assertNull(LaunchAd.parse(data, base))
        for (duration in listOf(-1, 0, 16)) assertNull(ad(base + path, duration))
        assertNull(ad("http://example.org", pkg = false))
        assertNull(ad("https://user:pass@example.org", pkg = false))
    }
    @Test fun onlyHostedPackagesCanRunScripts() {
        val page = ad(base + path)!!
        assertTrue(page.packaged)
        assertFalse(page.allows(URI(base + path + "?preview=1")))
        for (url in listOf(base + path + "#fragment", "https://other.org/api/$path", base + "admin/",
            base + path.replace("assets/1", "assets/0"))) assertNull(ad(url))
        val external = ad("https://example.org/page", 15, false)!!
        assertFalse(external.packaged)
        assertTrue(external.allows(URI("https://example.org/display")))
        assertFalse(external.allows(URI("https://other.org")))
    }
}
