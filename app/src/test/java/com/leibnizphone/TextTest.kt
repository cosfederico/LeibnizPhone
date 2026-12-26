package com.leibnizphone

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TextTest {
    @Test
    fun pastedNumbers() {
        assertEquals("+393331234567", dialable("Tel: +39 333-123 (4567)"))
        assertEquals("02123,1;2#", dialable("02 123,1;2#"))
        assertEquals("", dialable("ciao"))
    }

    @Test
    fun numberKeys() {
        assertEquals(numberKey("+39 333 1234567"), numberKey("3331234567"))
        assertEquals(numberKey("3331234567,,1"), numberKey("3331234567"))
    }

    @Test
    fun formattingInsertions() {
        assertEquals(listOf(2 to ' ', 6 to ' '), insertions("51145314", "51 1453 14"))
        assertEquals(emptyList<Pair<Int, Char>>(), insertions("123", "123"))
        assertNull(insertions("0039", "+39"))
    }

    @Test
    fun duplicates() {
        val d = findDuplicates(
            mapOf(1L to "Marco", 2L to "marco ", 3L to "Pepe", 4L to "Papà casa", 5L to "Altro"),
            listOf(1L to "333 1234567", 3L to "+39 333 7654321", 4L to "3337654321", 5L to "112", 5L to "3331234567"),
        )
        assertEquals(listOf(listOf(1L, 2L)), d.sameName)
        assertEquals(listOf(listOf(3L, 4L)), d.sameNumber)
    }

    @Test
    fun cards() {
        val round = parseCard(toVcard(Card("Rossi, Mario; Jr", listOf("+39333"), listOf("a@b.it"), "K,K")))!!
        assertEquals("Rossi, Mario; Jr", round.name)
        assertEquals(listOf("+39333"), round.phones)
        assertEquals(listOf("a@b.it"), round.emails)
        assertEquals("K,K", round.company)
        assertEquals("Mario Rossi", parseCard("BEGIN:VCARD\r\nN:Rossi;Mario;;;\r\nitem1.TEL;TYPE=CELL:1\r\nEND:VCARD")!!.name)
        val me = parseCard("MECARD:N:Rossi,Mario;TEL:333;EMAIL:x@y.z;;")!!
        assertEquals("Mario Rossi", me.name)
        assertEquals(listOf("333"), me.phones)
        assertEquals(listOf("112"), parseCard("tel:112")!!.phones)
        assertNull(parseCard("https://example.com"))
    }

    @Test
    fun clocks() {
        assertEquals("0:05", clock(5))
        assertEquals("1:01:01", clock(3661))
    }
}
