package com.notrckr.screenout

import org.junit.Assert.assertEquals
import org.junit.Test

class BitmapSampleTest {
    @Test
    fun phoneScreenshotIsNotReduced() {
        assertEquals(1, BitmapSample.sampleSize(width = 1080, height = 2400, maxEdge = 8192))
        assertEquals(1, BitmapSample.sampleSize(width = 1440, height = 3200, maxEdge = 8192))
    }

    @Test
    fun hugeImageIsReducedByPowersOfTwo() {
        assertEquals(2, BitmapSample.sampleSize(width = 9000, height = 4000, maxEdge = 8192))
        assertEquals(4, BitmapSample.sampleSize(width = 20000, height = 20000, maxEdge = 8192))
    }
}
