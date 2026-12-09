package id.arrumy.musemulti

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Uji parse HTML halaman Pemakaian (fungsi murni, tanpa Android).
 * Dijalankan di CI (testDebugUnitTest) sebelum assembleRelease.
 */
class TokenParseTest {

    @Test
    fun parseIndonesianLabels() {
        val html = "<html><body>" +
            "<div>Paket gratis</div><div>100% digunakan</div>" +
            "<div>Batas mingguan diatur ulang pada 10 Des</div>" +
            "<div>Token tambahan</div><div>6% digunakan (sisa 29 M token)</div>" +
            "<div>Tidak pernah kedaluwarsa</div>" +
            "</body></html>"
        val result = TokenFetcher.parseUsageHtml(html, 1_000L)
        assertEquals(100, result?.freePercent)
        assertEquals("10 Des", result?.freeResetText)
        assertEquals(6, result?.extraPercent)
        assertEquals("29 M", result?.extraRemainingText)
        assertEquals(TokenSource.AUTO, result?.source)
    }

    @Test
    fun parseIndonesianDateWithYear() {
        val html = "<html><body>" +
            "<div>Paket gratis 42% digunakan</div>" +
            "<div>Batas mingguan diatur ulang pada 10 Desember 2026</div>" +
            "<div>Token tambahan 24% digunakan (sisa 24 M token)</div>" +
            "</body></html>"
        val result = TokenFetcher.parseUsageHtml(html, 1_000L)
        assertEquals(42, result?.freePercent)
        assertEquals("10 Desember 2026", result?.freeResetText)
        assertEquals(24, result?.extraPercent)
        assertEquals("24 M", result?.extraRemainingText)
    }

    @Test
    fun parseJsShellReturnsNull() {
        // Halaman dirender JS: HTML awal hanya cangkang — parse HARUS gagal
        // (lalu berlaku fallback angka terakhir / entri manual).
        val html = "<html><head><script src=\"/app.js\"></script></head>" +
            "<body><div id=\"root\"></div></body></html>"
        assertNull(TokenFetcher.parseUsageHtml(html, 1_000L))
    }

    @Test
    fun parseFreeBlockOnly() {
        val html = "<html><body>" +
            "<div>Paket gratis 5% digunakan</div>" +
            "<div>Batas mingguan diatur ulang pada 5 Jan</div>" +
            "</body></html>"
        val result = TokenFetcher.parseUsageHtml(html, 1_000L)
        assertEquals(5, result?.freePercent)
        assertEquals("5 Jan", result?.freeResetText)
        assertEquals(-1, result?.extraPercent)
        assertEquals("", result?.extraRemainingText)
    }

    @Test
    fun parsePercentOutOfRangeReturnsNull() {
        val html = "<html><body><div>Paket gratis 150% digunakan</div></body></html>"
        assertNull(TokenFetcher.parseUsageHtml(html, 1_000L))
    }

    @Test
    fun parseEnglishFallbackLabels() {
        val html = "<html><body>" +
            "<div>Free plan</div><div>12% used</div>" +
            "<div>Weekly limit resets on Oct 5</div>" +
            "<div>Additional tokens</div><div>24% used</div>" +
            "</body></html>"
        val result = TokenFetcher.parseUsageHtml(html, 1_000L)
        assertEquals(12, result?.freePercent)
        assertEquals("Oct 5", result?.freeResetText)
        assertEquals(24, result?.extraPercent)
    }
}
