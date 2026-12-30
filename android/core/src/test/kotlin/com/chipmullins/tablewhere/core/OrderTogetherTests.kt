package com.chipmullins.tablewhere.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OrderTogetherTests {
    private val receiptText = """
        PEPPER'S MEXICAN GRILL
        ORDER #4471 PICKUP
        CHKN BRTO BWL        10.75
          + GUAC              2.50
        3 VEG TACO           11.00
        STK QUESADILLA       12.25
        CARNE ASADA BWL      12.50
        CHIPS/SALSA           3.50
        LG QUESO              6.00
        SUBTOTAL             58.50
        TAX                   3.51
        SERVICE FEE           2.99
        TIP                   9.00
        TOTAL                74.00
        VISA ****4417        74.00
    """.trimIndent()

    @Test fun money() {
        assertEquals(1325L, Money.parse("$13.25"))
        assertEquals(1300L, Money.parse("13"))
        assertEquals(1350L, Money.parse("13.5"))
        assertEquals(1325L, Money.parse("13,25"))
        assertEquals(-250L, Money.parse("-2.50"))
        assertNull(Money.parse("thirteen"))
        assertNull(Money.parse(""))
        assertEquals("$13.25", Money.format(1325))
        assertEquals("$0.05", Money.format(5))
        assertEquals("-$2.50", Money.format(-250))
    }

    @Test fun parsesTheReceipt() {
        val r = ReceiptParser.parse(receiptText)
        assertEquals(listOf("CHKN BRTO BWL", "GUAC", "VEG TACO", "STK QUESADILLA", "CARNE ASADA BWL", "CHIPS/SALSA", "LG QUESO"),
            r.lines.map { it.text })
        assertTrue(r.lines[1].isModifier)
        assertEquals(3, r.lines[2].quantity)
        assertEquals(5850L, r.itemsCents)
        assertEquals(5850L, r.subtotal)
        assertEquals(351L, r.tax); assertEquals(299L, r.fees); assertEquals(900L, r.tip)
        assertEquals(7400L, r.total)
        assertTrue(r.addsUp)
    }

    @Test fun parsesAnOrderEmail() {
        val r = ReceiptParser.parse("""
            1x Pad Thai $14.00
            Add shrimp $3.00
            2 x Spring Rolls $8.00
            Subtotal: $25.00
            Delivery Fee: $3.99
            Service Fee: $2.25
            Promo: -$5.00
            Taxes: $1.75
            Dasher Tip: $4.00
            Total: $31.99
            Paid with Visa
        """.trimIndent())
        assertEquals(listOf("Pad Thai", "Add shrimp", "Spring Rolls"), r.lines.map { it.text })
        assertTrue(r.lines[1].isModifier)
        assertEquals(2, r.lines[2].quantity)
        assertEquals(624L, r.fees); assertEquals(500L, r.discount); assertEquals(175L, r.tax); assertEquals(400L, r.tip)
        assertEquals(3199L, r.expectedTotal)
        assertTrue(r.addsUp)
    }

    @Test fun taxFlagsAndLowercase() {
        val r = ReceiptParser.parse(listOf("cheeseburger 9.50 T", "fries \$ 3.25 T", "subtotal 12.75", "sales tax 0.77", "total 13.52").joinToString("\n"))
        assertEquals(listOf("cheeseburger", "fries"), r.lines.map { it.text })
        assertEquals(1275L, r.itemsCents); assertEquals(77L, r.tax)
        assertTrue(r.addsUp)
    }

    @Test fun notesWhenItDoesntAddUp() {
        val r = ReceiptParser.parse("BURGER 10.00\nTOTAL 12.00")
        assertFalse(r.addsUp)
    }

    @Test fun foodThatSoundsLikeAPayment() {
        val r = ReceiptParser.parse("Cashew Chicken 13.50\nTri Tip Sandwich 14.00\nBag of Chips 2.00\nDelivery Special Pizza 9.00\nKick Off Platter 20.00\nTax 1.00\nTotal 59.50")
        assertEquals(listOf(1350L, 1400L, 200L, 900L, 2000L), r.lines.map { it.cents })
        assertEquals(listOf(100L, 0L, 0L, 0L, 5950L), listOf(r.tax, r.tip, r.fees, r.discount, r.total))
    }

    @Test fun realPaymentLinesStillSkipped() {
        val r = ReceiptParser.parse("Burger 10.00\nTax 0.60\nTotal 10.60\nCash 20.00\nVISA1234 10.60\nChange 9.40")
        assertEquals(listOf(1000L), r.lines.map { it.cents })
        assertEquals(listOf(60L, 0L, 0L, 0L, 1060L), listOf(r.tax, r.tip, r.fees, r.discount, r.total))
    }

    @Test fun bagFeeAndDiscountBetweenItems() {
        val r = ReceiptParser.parse("Paper Bag 0.10\nBurger 10.00\n20% off 2.00\nFries 3.00\nTotal 11.10")
        assertEquals(listOf(1000L, 300L), r.lines.map { it.cents })
        assertEquals(listOf(0L, 0L, 10L, 200L, 1110L), listOf(r.tax, r.tip, r.fees, r.discount, r.total))
    }

    @Test fun suggestedTipsArentAdded() {
        val r = ReceiptParser.parse("Burger 10.00\nTax 0.60\nTotal 10.60\n18% Tip 1.80\n20% Tip 2.00\n22% Tip 2.20")
        assertEquals(listOf(1000L), r.lines.map { it.cents })
        assertEquals(listOf(60L, 0L, 0L, 0L, 1060L), listOf(r.tax, r.tip, r.fees, r.discount, r.total))
    }

    @Test fun onePercentageTipCounts() {
        val r = ReceiptParser.parse("Burger 10.00\nGratuity (18%) 1.80\nTotal 11.80")
        assertEquals(listOf(1000L), r.lines.map { it.cents })
        assertEquals(listOf(0L, 180L, 0L, 0L, 1180L), listOf(r.tax, r.tip, r.fees, r.discount, r.total))
    }

    @Test fun totalAfterTheTip() {
        val r = ReceiptParser.parse("Burger 10.00\nTotal before tax 10.00\nTax 0.60\nTotal 10.60\nTip 2.00\nTotal 12.60")
        assertEquals(listOf(1000L), r.lines.map { it.cents })
        assertEquals(listOf(60L, 200L, 0L, 0L, 1260L), listOf(r.tax, r.tip, r.fees, r.discount, r.total))
    }

    @Test fun thousands() {
        val r = ReceiptParser.parse("Catering 1,150.00\nTax 69.00\nTotal $1,219.00")
        assertEquals(listOf(115000L), r.lines.map { it.cents })
        assertEquals(listOf(6900L, 0L, 0L, 0L, 121900L), listOf(r.tax, r.tip, r.fees, r.discount, r.total))
    }

    @Test fun shorthandFits() {
        assertTrue(ReceiptMatcher.fits("chkn", "chicken"))
        assertTrue(ReceiptMatcher.fits("brto", "burrito"))
        assertTrue(ReceiptMatcher.fits("bwl", "bowl"))
        assertTrue(ReceiptMatcher.fits("veg", "veggie"))
        assertTrue(ReceiptMatcher.fits("stk", "steak"))
        assertFalse(ReceiptMatcher.fits("taco", "tamale"))
        assertFalse(ReceiptMatcher.fits("bwl", "bagel"))
    }

    @Test fun matchesLinesToPeople() {
        val r = ReceiptParser.parse(receiptText)
        val orders = listOf(
            "sam" to "Chicken burrito bowl, no beans, extra guac",
            "priya" to "3 veggie tacos, mild",
            "marcus" to "Steak quesadilla",
            "dana" to "Large queso",
            "chip" to "Carne asada bowl",
        )
        val owners = ReceiptMatcher.match(r.lines, orders)
        assertEquals(listOf("sam", "sam", "priya", "marcus", "chip", null, "dana"), owners)
    }

    @Test fun twoPeopleSameThing() {
        val lines = listOf(ReceiptLine("CHKN BOWL", 1000), ReceiptLine("CHKN BOWL", 1000))
        val owners = ReceiptMatcher.match(lines, listOf("a" to "chicken bowl", "b" to "Chicken bowl please"))
        assertEquals(setOf("a", "b"), owners.toSet())
    }

    @Test fun splitAddsUpExactly() {
        val items = mapOf("sam" to 1325L, "priya" to 1100L, "marcus" to 1225L, "dana" to 950L, "chip" to 1250L)
        val shares = BillSplit.shares(items, extras = 351 + 299 + 900)
        assertEquals(7400L, shares.values.sum())
        assertEquals(1676L, shares["sam"]) // the mockup's $16.76
        val even = BillSplit.shares(items, extras = 1001, even = true)
        assertEquals(items.values.sum() + 1001, even.values.sum())
        // 1001 / 5 = 200.2: one person gets the extra cent.
        assertEquals(listOf(200L, 200L, 200L, 200L, 201L).sorted(), items.keys.map { even.getValue(it) - items.getValue(it) }.sorted())
    }

    @Test fun splitWithADiscountBiggerThanTip() {
        val shares = BillSplit.shares(mapOf("a" to 1000L, "b" to 500L), extras = -300)
        assertEquals(1200L, shares.values.sum())
        assertEquals(800L, shares["a"]); assertEquals(400L, shares["b"])
    }

    @Test fun sharedLineSplitsEvenly() {
        val lines = listOf(ReceiptLine("BOWL", 1000), ReceiptLine("CHIPS", 350))
        val items = BillSplit.itemCents(lines, listOf("a", BillSplit.EVERYONE), listOf("a", "b", "c"))
        assertEquals(1350L, items.values.sum())
        assertEquals(1000L + 117L, items["a"]) // 350 / 3 = 116.67: the remainder goes in order
    }

    @Test fun payLinks() {
        assertEquals("chip-m", PayLinks.cleanHandle("@chip-m", '@'))
        assertEquals("chipm", PayLinks.cleanHandle("\$chipm", '$'))
        assertNull(PayLinks.cleanHandle("no spaces allowed", '@'))
        assertEquals("https://venmo.com/chip-m?txn=pay&amount=16.76&note=Lunch%20at%20Pepper%27s", PayLinks.venmo("chip-m", 1676, "Lunch at Pepper's"))
        assertEquals("https://cash.app/\$chipm/16.76", PayLinks.cashApp("chipm", 1676))
    }

    @Test fun rowsFromCameraPieces() {
        val pieces = listOf(
            ReceiptPiece("10.75", 0.8, 0.301, 0.02), ReceiptPiece("CHKN BRTO BWL", 0.1, 0.30, 0.02),
            ReceiptPiece("TOTAL", 0.1, 0.50, 0.02), ReceiptPiece("10.75", 0.8, 0.503, 0.021),
        )
        assertEquals("CHKN BRTO BWL  10.75\nTOTAL  10.75", ReceiptRows.join(pieces))
        val r = ReceiptParser.parse(ReceiptRows.join(pieces))
        assertEquals(listOf("CHKN BRTO BWL"), r.lines.map { it.text })
        assertEquals(1075L, r.total)
    }

    @Test fun savedReceiptRoundTrip() {
        val r = Receipt(listOf(ReceiptLine("BOWL", 1000), ReceiptLine("GUAC", 250, 1, true), ReceiptLine("CHIPS", 350), ReceiptLine("TACO", 400)),
            null, 100, 50, 200, 0, 2350)
        val owners = listOf("sam", "sam", BillSplit.EVERYONE, "chip")
        val saved = SavedReceipt.from(r, owners, setOf("sam"))
        assertEquals(listOf("CHIPS", "TACO"), saved.lines.map { it.line.text })
        val back = SavedReceipt.fromMap(saved.toMap())!!
        val (rebuilt, o) = back.rebuilt(listOf("sam" to listOf(r.lines[0], r.lines[1])))
        assertEquals(r.expectedTotal, rebuilt.expectedTotal)
        assertEquals(listOf("sam", "sam", BillSplit.EVERYONE, "chip"), o)
        assertTrue(rebuilt.addsUp)
        val info = OrderInfo.fromMap(OrderInfo(covered = true, receipt = saved).toMap())!!
        assertTrue(info.covered)
        assertEquals(2, info.receipt!!.lines.size)
    }
}
