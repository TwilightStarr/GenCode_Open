package com.gencode.app.ui.browser

import com.gencode.app.ui.browser.LinkRouting.Target
import org.junit.Assert.assertEquals
import org.junit.Test

class LinkRoutingTest {

    @Test fun webLinksOpenInApp() {
        assertEquals(Target.IN_APP, LinkRouting.target("https://github.com/login/device"))
        assertEquals(Target.IN_APP, LinkRouting.target("http://100.64.0.5:4096/doc"))
        assertEquals(Target.IN_APP, LinkRouting.target("  HTTPS://GitHub.com  "))
    }

    @Test fun otherSchemesGoToSystem() {
        assertEquals(Target.EXTERNAL, LinkRouting.target("mailto:a@b.c"))
        assertEquals(Target.EXTERNAL, LinkRouting.target("tel:+905551112233"))
        assertEquals(Target.EXTERNAL, LinkRouting.target("market://details?id=com.termux"))
        assertEquals(Target.EXTERNAL, LinkRouting.target("intent://scan/#Intent;scheme=zxing;end"))
    }

    @Test fun dangerousOrEmptyLinksAreIgnored() {
        assertEquals(Target.IGNORE, LinkRouting.target(""))
        assertEquals(Target.IGNORE, LinkRouting.target("javascript:alert(1)"))
        assertEquals(Target.IGNORE, LinkRouting.target("file:///sdcard/x"))
        assertEquals(Target.IGNORE, LinkRouting.target("content://x/y"))
        assertEquals(Target.IGNORE, LinkRouting.target("github.com/x")) // önce normalize edilmeli
    }

    @Test fun normalizeAddsHttpsToBareLinks() {
        assertEquals("https://github.com/login/device", LinkRouting.normalize("github.com/login/device"))
        assertEquals("https://localhost:8080/x", LinkRouting.normalize("localhost:8080/x"))
        assertEquals("https://cdn.example/x", LinkRouting.normalize("//cdn.example/x"))
        assertEquals("http://a.b", LinkRouting.normalize("http://a.b"))
        assertEquals("mailto:a@b.c", LinkRouting.normalize("mailto:a@b.c"))
        assertEquals(Target.IN_APP, LinkRouting.target(LinkRouting.normalize("github.com/x")))
    }

    @Test fun hostForTitle() {
        assertEquals("github.com", LinkRouting.host("https://www.github.com/a/b?c=1"))
        assertEquals("", LinkRouting.host("not a url"))
    }
}
