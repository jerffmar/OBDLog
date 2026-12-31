package com.autometrics.ferrumobd.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DtcCatalogTest {
    @Test
    fun lookupLocalFindsKnownCodesCaseInsensitive() {
        val p0300 = DtcCatalog.lookupLocal("p0300")
        assertNotNull(p0300)
        assertEquals("P0300", p0300?.code)
        assertTrue(p0300?.title?.contains("ignição", ignoreCase = true) == true)

        val p0420 = DtcCatalog.lookupLocal("P0420")
        assertNotNull(p0420)
        assertEquals("Escape", p0420?.system)
    }

    @Test
    fun lookupLocalReturnsNullForUnknownCode() {
        assertNull(DtcCatalog.lookupLocal("P9999"))
    }

    @Test
    fun parseServerJsonSetsFromServerFlag() {
        val json = """{"code":"P1234","title":"Falha específica do fabricante","description":"Detalhe vindo do servidor.","system":"Motor","severity":"high"}"""
        val entry = DtcCatalog.parseServerJson(json)
        assertNotNull(entry)
        assertEquals("P1234", entry?.code)
        assertEquals("Falha específica do fabricante", entry?.title)
        assertEquals("Detalhe vindo do servidor.", entry?.description)
        assertEquals("Motor", entry?.system)
        assertEquals("high", entry?.severity)
        assertTrue(entry?.fromServer == true)
    }
}
