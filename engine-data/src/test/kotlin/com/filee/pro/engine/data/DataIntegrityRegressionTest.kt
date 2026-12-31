package com.filee.pro.engine.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DataIntegrityRegressionTest {

    private fun convert(raw: String, from: String, to: String) =
        StructuredDataConverter.convert(raw, from, to)

    @Test
    fun csvKeepsLeadingZerosTrailingZerosAndLongIds() {
        val json = convert("phone,version,id,n\n09123456789,1.10,123456789012345678901234,42", "CSV", "JSON")
        assertTrue(json, json.contains("\"09123456789\""))
        assertTrue(json, json.contains("\"1.10\""))
        assertTrue(json, json.contains("\"123456789012345678901234\""))
        assertTrue(json, json.contains("\"n\": 42"))
    }

    @Test
    fun csvKeepsNanAndInfinityAsText() {
        val json = convert("a,b\nNaN,Infinity", "CSV", "JSON")
        assertTrue(json, json.contains("\"NaN\""))
        assertTrue(json, json.contains("\"Infinity\""))
    }

    @Test
    fun xmlKeepsPersianTagNamesAndProducesValidNames() {
        val xml = convert("نام,1st\nعلی,x", "CSV", "XML")
        assertTrue(xml, xml.contains("<نام>علی</نام>"))
        assertTrue(xml, xml.contains("<_1st>x</_1st>"))
        convert(xml, "XML", "JSON")
    }

    @Test
    fun tomlArraysKeepNumberTypes() {
        val json = StructuredDataConverter.convert("a = [1, 2, \"3\"]", "TOML", "JSON", pretty = false)
        assertEquals("{\"a\":[1,2,\"3\"]}", json)
    }

    @Test(expected = IllegalStateException::class)
    fun geoInputWithoutAnyUsableGeometryFailsInsteadOfWritingEmptyFile() {
        GeospatialConverter.convert("name,lat,lon\na,x,y", "CSV", "GEOJSON")
    }

    @Test
    fun geoCsvHonoursQuotedCommas() {
        val wkt = GeospatialConverter.convert("name,lat,lon\n\"Tehran, IR\",35.7,51.4", "CSV", "WKT")
        assertEquals("POINT (51.4 35.7)", wkt)
    }
}
