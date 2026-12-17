package com.livetv.app.data

import org.junit.Assert.assertEquals
import org.junit.Test

class PosterUrlTest {
    private val api = "https://example.org/api/list?key=123"
    @Test fun rootPath() = assertEquals("https://example.org/a.jpg", posterUrl("/a.jpg", api))
    @Test fun relativePath() = assertEquals("https://example.org/api/a.jpg", posterUrl("a.jpg", api))
    @Test fun cdn() = assertEquals("https://img.example.org/a.jpg", posterUrl("//img.example.org/a.jpg", api))
    @Test fun signedUrl() = assertEquals("http://example.org/a?sig=abc", posterUrl("http://example.org/a?sig=abc", api))
    @Test fun missing() = assertEquals("", posterUrl(" ", api))
    @Test fun unsupported() = assertEquals("", posterUrl("file:///tmp/a.jpg", api))
}
