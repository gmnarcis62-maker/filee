package com.filee.pro.engine.media

import org.junit.Assert.assertEquals
import org.junit.Test

class LrcRegressionTest {
    @Test
    fun lineWithSeveralTimestampsProducesOneCuePerTimestampInTimeOrder() {
        val cues = SubtitleConverter.parse("LRC", "[00:01.00][00:09.00]تکرار\n[00:05.00]میانه")
        assertEquals(listOf("تکرار", "میانه", "تکرار"), cues.map { it.text })
        assertEquals(listOf(1000L, 5000L, 9000L), cues.map { it.startMs })
    }
}
