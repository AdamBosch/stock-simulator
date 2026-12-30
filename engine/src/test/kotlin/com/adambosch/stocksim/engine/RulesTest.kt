package com.adambosch.stocksim.engine

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate

class RulesTest {
    private val t0 = Instant.parse("2026-12-01T15:00:00Z")
    private val fresh = Account.new(t0)
    private fun d(s: String) = BigDecimal(s)
    private fun shares(s: String) = Amount.Shares(d(s))
    private fun dollars(s: String) = Amount.Dollars(d(s))

    private fun Account.trade(type: OrderType, amount: Amount, price: String, symbol: String = "ABC") =
        Rules.trade(this, symbol, symbol, type, amount, d(price), t0)

    private fun TradeResult.ok() = (this as? TradeResult.Done ?: error((this as TradeResult.Rejected).reason)).account
    private fun TradeResult.reason() = (this as TradeResult.Rejected).reason
    private fun assertMoney(expected: String, actual: BigDecimal?) =
        assertTrue("expected $expected but was $actual", actual != null && d(expected).compareTo(actual) == 0)

    private fun Account.assertLedgerBalances() =
        assertMoney((cash - startingCash).toPlainString(), activity.fold(BigDecimal.ZERO) { a, b -> a + b.cashChange })

    @Test fun `buy then sell half keeps cost and profit exact`() {
        val bought = fresh.trade(OrderType.BUY, shares("10"), "100").ok()
        assertMoney("4000", bought.cash)
        assertMoney("5000", bought.equity(mapOf("ABC" to d("100"))))
        assertMoney("5200", bought.equity(mapOf("ABC" to d("120"))))
        val sold = bought.trade(OrderType.SELL, shares("5"), "120").ok()
        assertMoney("4600", sold.cash)
        assertMoney("500", sold.position("ABC")!!.basis)
        assertMoney("100", sold.activity.last().profit)
        sold.assertLedgerBalances()
    }

    @Test fun `buying more averages the cost`() {
        val a = fresh.trade(OrderType.BUY, shares("10"), "100").ok().trade(OrderType.BUY, shares("10"), "50").ok()
        assertMoney("75", a.position("ABC")!!.averagePrice)
    }

    @Test fun `dollar orders buy fractions and never overspend`() {
        val a = fresh.trade(OrderType.BUY, dollars("5000"), "687.31").ok()
        assertTrue(a.cash.signum() >= 0)
        assertMoney("7.274737", a.position("ABC")!!.quantity)
        val out = a.trade(OrderType.SELL, Amount.All, "687.31").ok()
        assertMoney("5000", out.cash)
        assertTrue(out.positions.isEmpty())
    }

    @Test fun `short example from the plan matches to the cent`() {
        val a = fresh.trade(OrderType.SHORT, shares("10"), "100").ok()
        assertMoney("4500", a.cash)
        assertMoney("1500", a.position("ABC")!!.locked)
        assertMoney("5000", a.equity(mapOf("ABC" to d("100"))))
        assertMoney("200", a.position("ABC")!!.profit(d("80")))
        assertMoney("-150", a.position("ABC")!!.profit(d("115")))
        assertMoney("115.38", Rules.shortLimitPrice(a.position("ABC")!!))

        assertEquals(a, Rules.closeRiskyShorts(a, mapOf("ABC" to d("115.38")), t0))
        val forced = Rules.closeRiskyShorts(a, mapOf("ABC" to d("115.39")), t0)
        assertTrue(forced.positions.isEmpty())
        assertEquals(ActivityKind.FORCED_COVER, forced.activity.last().kind)
        assertMoney("4846.10", forced.cash)
        forced.assertLedgerBalances()

        val won = a.trade(OrderType.COVER, Amount.All, "80").ok()
        assertMoney("5200", won.cash)
    }

    @Test fun `partial covers release the right share and leave no stray cents`() {
        var a = fresh.trade(OrderType.SHORT, shares("3"), "33.33").ok()
        a = a.trade(OrderType.COVER, shares("1"), "30").ok()
        a = a.trade(OrderType.COVER, shares("1"), "30").ok()
        a = a.trade(OrderType.COVER, Amount.All, "30").ok()
        assertTrue(a.positions.isEmpty())
        assertMoney("5009.99", a.cash)
        assertMoney("9.99", a.activity.mapNotNull { it.profit }.fold(BigDecimal.ZERO, BigDecimal::add))
        a.assertLedgerBalances()
    }

    @Test fun `a price jump can push cash below zero`() {
        val a = fresh.trade(OrderType.SHORT, dollars("10000"), "100").ok()
        assertMoney("0", a.cash)
        val forced = Rules.closeRiskyShorts(a, mapOf("ABC" to d("200")), t0)
        assertMoney("-5000", forced.cash)
        assertTrue("Not enough cash" in forced.trade(OrderType.BUY, shares("1"), "1").reason())
    }

    @Test fun `invalid trades are refused with a reason`() {
        assertTrue("Not enough cash" in fresh.trade(OrderType.BUY, shares("51"), "100").reason())
        assertTrue("Not enough cash" in fresh.trade(OrderType.SHORT, dollars("10000.01"), "0.01").reason())
        assertTrue("do not own" in fresh.trade(OrderType.SELL, shares("1"), "100").reason())
        assertTrue("not short" in fresh.trade(OrderType.COVER, shares("1"), "100").reason())
        assertTrue("too small" in fresh.trade(OrderType.BUY, shares("0"), "100").reason())
        assertTrue("too small" in fresh.trade(OrderType.BUY, shares("-1"), "100").reason())
        assertTrue("No price" in fresh.trade(OrderType.BUY, shares("1"), "0").reason())
        val long = fresh.trade(OrderType.BUY, shares("1"), "100").ok()
        assertTrue("only have 1 shares" in long.trade(OrderType.SELL, shares("2"), "100").reason())
        assertTrue("Sell your shares first" in long.trade(OrderType.SHORT, shares("1"), "100").reason())
        val short = fresh.trade(OrderType.SHORT, shares("1"), "100").ok()
        assertTrue("Close the short first" in short.trade(OrderType.BUY, shares("1"), "100").reason())
    }

    @Test fun `waiting orders fill at the open or explain why not`() {
        val placed = Rules.placePending(fresh, "ABC", "ABC", OrderType.BUY, shares("40"), d("100"), t0).ok()
        assertMoney("5000", placed.cash)
        assertTrue(Rules.placePending(placed, "ABC", "ABC", OrderType.BUY, shares("1"), d("100"), t0) is TradeResult.Rejected)
        val id = placed.pending.single().id

        val filled = Rules.fillPending(placed, id, d("110"), t0)
        assertMoney("600", filled.cash)
        assertTrue(filled.pending.isEmpty())

        val refused = Rules.fillPending(placed, id, d("130"), t0)
        assertMoney("5000", refused.cash)
        assertEquals(ActivityKind.REJECTED, refused.activity.last().kind)
        assertTrue(refused.pending.isEmpty())

        assertTrue(Rules.cancelPending(placed, id, t0).pending.isEmpty())
    }

    @Test fun `splits change the share count but not the value`() {
        val split = CorporateAction.Split("s1", "ABC", LocalDate.of(2026, 12, 5), d("4"), d("1"))
        val long = Rules.applyAction(fresh.trade(OrderType.BUY, shares("10"), "100").ok(), split)
        assertMoney("40", long.position("ABC")!!.quantity)
        assertMoney("5000", long.equity(mapOf("ABC" to d("25"))))
        assertEquals(long, Rules.applyAction(long, split))

        val short = Rules.applyAction(fresh.trade(OrderType.SHORT, shares("10"), "100").ok(), split)
        assertEquals(short, Rules.closeRiskyShorts(short, mapOf("ABC" to d("28.84")), t0))
        assertTrue(Rules.closeRiskyShorts(short, mapOf("ABC" to d("28.85")), t0).positions.isEmpty())

        val renamed = Rules.applyAction(
            fresh.trade(OrderType.BUY, shares("10"), "1").ok(),
            CorporateAction.Split("s2", "ABC", LocalDate.of(2026, 12, 5), d("1"), d("10"), "ABD"),
        )
        assertNull(renamed.position("ABC"))
        assertMoney("1", renamed.position("ABD")!!.quantity)
    }

    @Test fun `dividends pay owners, charge shorts and skip late buyers`() {
        val dividend = CorporateAction.Dividend("d1", "ABC", LocalDate.of(2026, 12, 5), d("0.24"))
        val long = Rules.applyAction(fresh.trade(OrderType.BUY, shares("10"), "100").ok(), dividend)
        assertMoney("4002.40", long.cash)
        assertMoney("4002.40", Rules.applyAction(long, dividend).cash)
        val short = Rules.applyAction(fresh.trade(OrderType.SHORT, shares("10"), "100").ok(), dividend)
        assertMoney("4497.60", short.cash)
        val sameDay = dividend.copy(id = "d2", exDate = LocalDate.of(2026, 12, 1))
        assertMoney("4000", Rules.applyAction(fresh.trade(OrderType.BUY, shares("10"), "100").ok(), sameDay).cash)
    }

    @Test fun `daily value keeps one entry per day and survives saving`() {
        val day = LocalDate.of(2026, 12, 1)
        var a = fresh.trade(OrderType.BUY, shares("10"), "100").ok()
        a = Rules.recordValue(a, mapOf("ABC" to d("110")), d("600"), day)
        a = Rules.recordValue(a, mapOf("ABC" to d("120")), d("610"), day)
        assertMoney("5200", a.daily.single().value)
        assertMoney("600", a.benchmarkStart)
        assertEquals(a, Rules.recordValue(a, emptyMap(), d("610"), day.plusDays(1)))
        a = Rules.placePending(a, "XYZ", "XYZ", OrderType.BUY, dollars("10"), d("5"), t0).ok()
        assertEquals(a, Json.decodeFromString<Account>(Json.encodeToString(Account.serializer(), a)))
    }
}
