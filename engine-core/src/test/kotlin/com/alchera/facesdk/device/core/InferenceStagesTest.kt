package com.alchera.facesdk.device.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class InferenceStagesTest {
    /** 꺼져 있는 extension까지 나열하면 정작 봐야 할 값이 묻힌다. */
    @Test
    fun describeSkipsStagesThatWereNotCalled() {
        val stages = InferenceStages(inputMs = 12, detectMs = 140, livenessMs = 600)

        assertEquals("input=12 detect=140 liveness=600", stages.describe())
    }

    @Test
    fun describeMarksAnEmptyMeasurement() {
        assertEquals("-", InferenceStages().describe())
        assertNull(InferenceStages().slowest)
    }

    @Test
    fun slowestPointsAtTheBottleneck() {
        val stages = InferenceStages(inputMs = 12, detectMs = 140, faceQualityMs = 800, livenessMs = 600)

        assertEquals("quality" to 800L, stages.slowest)
    }

    @Test
    fun windowAverageDividesEveryStage() {
        val window = InferenceStages(inputMs = 30, detectMs = 300) +
            InferenceStages(inputMs = 10, detectMs = 100, maskMs = 20)

        assertEquals(InferenceStages(inputMs = 20, detectMs = 200, maskMs = 10), window.averagedOver(2))
    }

    @Test
    fun averagingZeroFramesDoesNotDivideByZero() {
        assertEquals(InferenceStages(), InferenceStages(detectMs = 100).averagedOver(0))
    }
}
