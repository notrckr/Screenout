package com.notrckr.screenout

/** Power-of-two sample size so a decode stays within [maxEdge] on the longer side. */
internal object BitmapSample {
    fun sampleSize(width: Int, height: Int, maxEdge: Int): Int {
        if (width <= 0 || height <= 0 || maxEdge <= 0) return 1
        var sample = 1
        while (width / sample > maxEdge || height / sample > maxEdge) {
            val next = sample * 2
            if (next <= sample) return sample
            sample = next
        }
        return sample
    }
}
