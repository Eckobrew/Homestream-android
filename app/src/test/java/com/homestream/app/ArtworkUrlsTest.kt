package com.homestream.app

import org.junit.Assert.*
import org.junit.Test
import okhttp3.HttpUrl.Companion.toHttpUrl

class ArtworkUrlsTest {
    @Test fun sizesCardBackdropsWithoutUpscalingPosters() {
        assertEquals("https://image.tmdb.org/t/p/w780/art.jpg", ArtworkUrls.card("https://image.tmdb.org/t/p/original/art.jpg"))
        assertEquals("https://image.tmdb.org/t/p/w500/poster.jpg", ArtworkUrls.card("https://image.tmdb.org/t/p/w500/poster.jpg"))
    }
    @Test fun resizesProxyArtworkButPreservesScopedAndNativeRequests() {
        val raw = "https://media.example/api/mobile/v1/image?url=https%3A%2F%2Fimage.tmdb.org%2Ft%2Fp%2Foriginal%2Fart.jpg"
        assertEquals("https://image.tmdb.org/t/p/w780/art.jpg", ArtworkUrls.card(raw).toHttpUrl().queryParameter("url"))
        val scoped = "$raw&itemId=restricted"
        assertEquals(scoped, ArtworkUrls.card(scoped))
        val native = "https://media.example/api/native/stream?artwork=photo.jpg"
        assertEquals(native, ArtworkUrls.card(native))
    }
    @Test fun leavesUnrecognisedHostsAlone() {
        val raw = "https://example.org/t/p/original/art.jpg"
        assertEquals(raw, ArtworkUrls.card(raw))
    }
}
