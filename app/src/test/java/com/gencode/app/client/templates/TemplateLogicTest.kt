package com.gencode.app.client.templates

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TemplateLogicTest {
    private val fix = TemplateLogic.BUILT_IN.first { it.id == "fix" }

    @Test fun draftFillsTheSlot() {
        val out = TemplateLogic.apply(fix, "  giriş ekranı çöküyor ")
        assertTrue(out.startsWith("Şu hatayı düzelt: giriş ekranı çöküyor\n\n"))
        assertFalse(out.contains(TemplateLogic.SLOT))
    }

    @Test fun emptyDraftMovesSlotLineToEndForTyping() {
        val out = TemplateLogic.apply(fix, "")
        assertFalse(out.contains(TemplateLogic.SLOT))
        assertTrue(out.endsWith("\n\nŞu hatayı düzelt: "))
        assertTrue(out.startsWith("Önce hatanın nedenini bul"))
    }

    @Test fun templateWithoutSlotAppendsDraft() {
        val t = TaskTemplate("u", "Kendi", "Kodu biçimlendir.")
        assertEquals("Kodu biçimlendir.", TemplateLogic.apply(t, " "))
        assertEquals("Kodu biçimlendir.\n\nsrc/ altı", TemplateLogic.apply(t, "src/ altı"))
    }

    @Test fun builtInsAreValidAndUnique() {
        assertEquals(TemplateLogic.BUILT_IN.size, TemplateLogic.BUILT_IN.map { it.id }.toSet().size)
        TemplateLogic.BUILT_IN.forEach {
            assertTrue(it.title, TemplateLogic.SLOT in it.body)
            assertTrue(it.builtIn)
        }
    }

    @Test fun validation() {
        assertNull(TemplateLogic.validate(" ", "x"))
        assertNull(TemplateLogic.validate("a", " "))
        assertNull(TemplateLogic.validate("a".repeat(41), "x"))
        assertEquals("Başlık" to "Metin", TemplateLogic.validate(" Başlık ", " Metin "))
        val custom = listOf(TaskTemplate("u1", "K", "M"))
        assertEquals("u1", TemplateLogic.all(custom).last().id)
    }
}
