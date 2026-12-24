package de.ictbaden.industrialkioskbrowser.scanner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import zxingcpp.BarcodeReader

class SymbologiesTest {

    @Test
    fun `zxing formats map to canonical names`() {
        assertEquals("ean13", Symbologies.fromZxing("EAN_13"))
        assertEquals("ean13", Symbologies.fromZxing("ISBN"))
        assertEquals("qr", Symbologies.fromZxing("QR_CODE"))
        assertEquals("qr", Symbologies.fromZxing("QR_CODE_MODEL_2"))
        assertEquals("microqr", Symbologies.fromZxing("MICRO_QR_CODE"))
        assertEquals("code39", Symbologies.fromZxing("CODE_39_EXT"))
        assertEquals("code39", Symbologies.fromZxing("PZN"))
        assertEquals("databarexpanded", Symbologies.fromZxing("DATA_BAR_EXP_STK"))
        assertEquals("databarlimited", Symbologies.fromZxing("DATA_BAR_LTD"))
        assertEquals("databar", Symbologies.fromZxing("DATA_BAR_OMNI"))
        assertEquals("pdf417", Symbologies.fromZxing("COMPACT_PDF_417"))
        assertEquals("micropdf417", Symbologies.fromZxing("MICRO_PDF_417"))
        assertEquals("itf", Symbologies.fromZxing("ITF_14"))
        assertEquals("aztec", Symbologies.fromZxing("AZTEC_RUNE"))
        assertNull(Symbologies.fromZxing("DX_FILM_EDGE"))
        assertNull(Symbologies.fromZxing(null))
    }

    @Test
    fun `every canonical name has zxing formats that exist`() {
        val known = BarcodeReader.Format.entries.map { it.name }.toSet()
        for (name in Symbologies.BARCODES) {
            val formats = Symbologies.toZxing(listOf(name))
            assertTrue("$name has no zxing format", formats.isNotEmpty())
            assertTrue("$name: $formats not all known", known.containsAll(formats))
            // and they map back to the same name
            formats.forEach { assertEquals(name, Symbologies.fromZxing(it)) }
        }
        assertTrue(Symbologies.toZxing(emptyList()).isEmpty())
    }

    @Test
    fun `ocr and nfc are known for rules but no barcode format`() {
        assertTrue(Symbologies.isKnown("ocr") && Symbologies.isKnown("nfc"))
        assertTrue("ocr" in Symbologies.ALL && "ocr" !in Symbologies.BARCODES)
        assertTrue(Symbologies.toZxing(listOf("ocr", "nfc")).isEmpty())
        assertEquals("nfc", Symbologies.of("nfc"))
        assertEquals("Text (OCR)", Symbologies.displayName("ocr"))
    }

    @Test
    fun `datawedge label types map to canonical names`() {
        assertEquals("ean13", Symbologies.fromDataWedge("LABEL-TYPE-EAN13"))
        assertEquals("ean13", Symbologies.fromDataWedge("EAN13"))
        assertEquals("upce", Symbologies.fromDataWedge("LABEL-TYPE-UPCE1"))
        assertEquals("code128", Symbologies.fromDataWedge("LABEL-TYPE-EAN128"))
        assertEquals("itf", Symbologies.fromDataWedge("LABEL-TYPE-I2OF5"))
        assertEquals("qr", Symbologies.fromDataWedge("LABEL-TYPE-QRCODE"))
        assertEquals("datamatrix", Symbologies.fromDataWedge("LABEL-TYPE-GS1-DATAMATRIX"))
        assertEquals("databarexpanded", Symbologies.fromDataWedge("LABEL-TYPE-GS1-DATABAR-EXP"))
        assertNull(Symbologies.fromDataWedge("LABEL-TYPE-POSTNET"))
    }

    @Test
    fun `aim identifiers map to canonical names`() {
        val expected = mapOf(
            "]A0" to "code39", "]C0" to "code128", "]C1" to "code128", "]E4" to "ean8", "]F0" to "codabar", "]G0" to "code93",
            "]I1" to "itf", "]L0" to "pdf417", "]L4" to "micropdf417", "]Q1" to "qr", "]Q3" to "qr", "]U0" to "maxicode",
            "]d1" to "datamatrix", "]d2" to "datamatrix", "]z0" to "aztec",
            // MSI, telepen, Code 11, composite, "other": no canonical name.
            "]M0" to null, "]B0" to null, "]H3" to null, "]e1" to null, "]X0" to null, "]" to null, "E0" to null, "" to null,
        )
        for ((id, name) in expected) assertEquals(id, name, Symbologies.of(id, "12345678"))
        // Upper and lower case are different symbologies: ]E4 is EAN-8, ]e0 GS1 DataBar.
        assertEquals("databar", Symbologies.of("]e0", "0104006381333931"))
        assertEquals("databar", Symbologies.of("]e0", "04006381333931"))
        assertEquals("databarexpanded", Symbologies.of("]e0", "01040063813339311726123110ABC"))
    }

    @Test
    fun `one aim identifier for ean and upc is told apart by the length`() {
        assertEquals("ean13", Symbologies.of("]E0", "4006381333931"))
        assertEquals("ean13", Symbologies.of("]E0", "4006381333931\r\n"))
        assertEquals("upca", Symbologies.of("]E0", "036000291452"))
        assertEquals("upce", Symbologies.of("]E0", "01234565"))
        assertEquals("ean13", Symbologies.of("]E3", "400638133393112345"))
        assertEquals("upca", Symbologies.of("]E3", "03600029145212"))
        assertNull(Symbologies.of("]E0", "123"))
        assertNull(Symbologies.of("]E0"))
        assertNull(Symbologies.of("]E1", "12"))
    }

    @Test
    fun `honeywell code identifiers depend on upper and lower case`() {
        val expected = mapOf(
            "d" to "ean13", "D" to "ean8", "c" to "upca", "E" to "upce", "e" to "itf", "j" to "code128", "I" to "code128",
            "i" to "code93", "b" to "code39", "a" to "codabar", "w" to "datamatrix", "s" to "qr", "r" to "pdf417",
            "R" to "micropdf417", "y" to "databar", "{" to "databarlimited", "}" to "databarexpanded", "z" to "aztec", "x" to "maxicode",
            "g" to null, "h" to null, "" to null, null to null,
        )
        for ((id, name) in expected) assertEquals(id, name, Symbologies.fromHoneywell(id))
        // Only for Honeywell: other scanner apps send other letters.
        assertNull(Symbologies.of("d", "4006381333931"))
    }

    @Test
    fun `of accepts every source`() {
        assertEquals("ean13", Symbologies.of("ean13"))
        assertEquals("ean13", Symbologies.of("EAN_13"))
        assertEquals("ean13", Symbologies.of("EAN13"))
        assertEquals("qr", Symbologies.of("QRCODE"))
        assertNull(Symbologies.of("unknown"))
        assertNull(Symbologies.of(null))
    }
}
