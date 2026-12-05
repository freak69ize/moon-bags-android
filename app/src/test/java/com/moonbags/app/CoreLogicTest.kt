package com.moonbags.app

import com.moonbags.app.domain.CompactMoney
import org.junit.Assert.assertEquals
import org.junit.Test

class CoreLogicTest {
    @Test
    fun compactMarketCaps() {
        assertEquals("$3.42T", CompactMoney.format(3.42e12, "usd"))
        assertEquals("$845.2B", CompactMoney.format(845.2e9, "usd"))
        assertEquals("$12.4M", CompactMoney.format(12.4e6, "usd"))
    }
}