package com.filee.pro.engine.cad3d

import org.junit.Assert.assertEquals
import org.junit.Test

class DxfEntityRegressionTest {
    private fun dxf(vararg tokens: String) = DxfCadConverter.parseAsciiDxf(tokens.joinToString("\n"))

    @Test
    fun insertExpandsBlockWithScaleRotationAndOffset() {
        val entities = dxf(
            "0", "SECTION", "2", "BLOCKS", "0", "BLOCK", "2", "B", "10", "0", "20", "0",
            "0", "LINE", "10", "0", "20", "0", "11", "1", "21", "0", "0", "ENDBLK", "0", "ENDSEC",
            "0", "SECTION", "2", "ENTITIES", "0", "INSERT", "2", "B", "10", "5", "20", "5",
            "41", "2", "42", "2", "50", "90", "0", "ENDSEC", "0", "EOF"
        )
        val line = entities.single() as DxfEntity.Line
        assertEquals(5.0, line.x2, 1e-9)
        assertEquals(7.0, line.y2, 1e-9)
    }

    @Test
    fun ellipseAndSplineAreNotDropped() {
        val entities = dxf(
            "0", "SECTION", "2", "ENTITIES",
            "0", "ELLIPSE", "10", "0", "20", "0", "11", "4", "21", "0", "40", "0.5",
            "0", "SPLINE", "71", "2", "40", "0", "40", "0", "40", "0", "40", "1", "40", "1", "40", "1",
            "10", "0", "20", "0", "10", "1", "20", "2", "10", "2", "20", "0",
            "0", "ENDSEC", "0", "EOF"
        )
        assertEquals(2, entities.size)
        val spline = entities[1] as DxfEntity.Polyline
        assertEquals(2.0, spline.points.last().first, 1e-9)
        assertEquals(1.0, spline.points[spline.points.size / 2].second, 1e-9)
    }
}
