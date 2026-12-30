package com.chipmullins.tablewhere.core

import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * Order together (1.5): the organizer picks where they're ordering from, the
 * group adds what they want, the organizer places the order, scans the
 * receipt, and everyone sees their share when the food arrives.
 * Same rules as Swift `OrderTogether.swift`; money is always whole cents.
 */
enum class OrderStage(val raw: String) {
    /** Taking orders (until the organizer places it, or the order-by time). */
    COLLECTING("collecting"),
    /** Placed with the restaurant; the organizer may be entering the receipt. */
    PLACED("placed"),
    /** The food's here, with everyone's share. */
    ARRIVED("arrived");

    companion object {
        fun from(raw: String?): OrderStage = entries.firstOrNull { it.raw == raw } ?: COLLECTING
    }
}

enum class PickupKind(val raw: String, val label: String) {
    PICKUP("pickup", "Pickup"), DELIVERY("delivery", "Delivery");

    companion object {
        fun from(raw: String?): PickupKind = entries.firstOrNull { it.raw == raw } ?: PICKUP
    }
}

/** The order's details on the plan (GroupSession.order). Saved as the "order" map. */
data class OrderInfo(
    val stage: OrderStage = OrderStage.COLLECTING,
    val kind: PickupKind = PickupKind.PICKUP,
    /** The organizer's payment handles, without @ or $. */
    val venmo: String? = null,
    val cashApp: String? = null,
    /** "Front desk", with Food's here. */
    val arrivedNote: String? = null,
    /** Who has added an order. Their orders stay private. */
    val ordered: Map<String, Boolean> = emptyMap(),
    /** Tax, fees and tip were split evenly instead of by order size. */
    val splitEvenly: Boolean = false,
    /** The receipt's total, in cents, once it's sent. */
    val totalCents: Long? = null,
    /** Nobody pays anyone back (the company or the organizer is covering it). */
    val covered: Boolean = false,
    /** What the organizer last sent, so they can change it later (SavedReceipt). */
    val receipt: SavedReceipt? = null,
) {
    val orderedCount: Int get() = ordered.values.count { it }
    val splits: Boolean get() = !covered

    fun toMap(): Map<String, Any> = buildMap {
        put("stage", stage.raw); put("kind", kind.raw); put("ordered", ordered); put("splitEvenly", splitEvenly)
        put("covered", covered)
        venmo?.let { put("venmo", it) }; cashApp?.let { put("cashApp", it) }
        arrivedNote?.let { put("arrivedNote", it) }; totalCents?.let { put("totalCents", it) }
        receipt?.let { put("receipt", it.toMap()) }
    }

    companion object {
        @Suppress("UNCHECKED_CAST")
        fun fromMap(map: Map<String, Any?>?): OrderInfo? = map?.let {
            OrderInfo(
                OrderStage.from(it["stage"] as? String), PickupKind.from(it["kind"] as? String),
                it["venmo"] as? String, it["cashApp"] as? String, it["arrivedNote"] as? String,
                (it["ordered"] as? Map<String, Any?>)?.mapNotNull { (k, v) -> (v as? Boolean)?.let { b -> k to b } }?.toMap() ?: emptyMap(),
                it["splitEvenly"] as? Boolean ?: false, (it["totalCents"] as? Number)?.toLong(),
                it["covered"] as? Boolean ?: false, SavedReceipt.fromMap(it["receipt"] as? Map<String, Any?>),
            )
        }
    }
}

/** A receipt line and who it went to ([BillSplit.EVERYONE] for split with everyone). */
data class OwnedLine(val line: ReceiptLine, val owner: String)

/**
 * The receipt's bottom and the lines that aren't on anyone's order (OrderInfo.receipt):
 * lines split with everyone, and the organizer's own food when they didn't add an order.
 */
data class SavedReceipt(
    val tax: Long = 0, val fees: Long = 0, val tip: Long = 0, val discount: Long = 0, val total: Long? = null,
    val lines: List<OwnedLine> = emptyList(),
) {
    fun toMap(): Map<String, Any> = buildMap {
        put("tax", tax); put("fees", fees); put("tip", tip); put("discount", discount)
        total?.let { put("total", it) }
        put("lines", lines.map { mapOf("text" to it.line.text, "cents" to it.line.cents, "quantity" to it.line.quantity,
            "isModifier" to it.line.isModifier, "owner" to it.owner) })
    }

    /** The receipt as it was sent, back together: each order's lines (in the order given), then the others. */
    fun rebuilt(orders: List<Pair<String, List<ReceiptLine>>>): Pair<Receipt, List<String?>> {
        val lines = mutableListOf<ReceiptLine>()
        val owners = mutableListOf<String?>()
        for ((id, ls) in orders) { lines += ls; owners += ls.map { id } }
        for (o in this.lines) { lines += o.line; owners += o.owner }
        return Receipt(lines, null, tax, fees, tip, discount, total) to owners
    }

    companion object {
        /** What to save after sending: the bottom, and the lines no order holds. */
        fun from(receipt: Receipt, owners: List<String?>, ordersHeld: Set<String>) = SavedReceipt(
            receipt.tax, receipt.fees, receipt.tip, receipt.discount, receipt.total,
            receipt.lines.indices.mapNotNull { i -> owners.getOrNull(i)?.takeIf { it !in ordersHeld }?.let { OwnedLine(receipt.lines[i], it) } }.take(40),
        )

        @Suppress("UNCHECKED_CAST")
        fun fromMap(m: Map<String, Any?>?): SavedReceipt? = m?.let {
            fun n(k: String) = (it[k] as? Number)?.toLong() ?: 0L
            SavedReceipt(n("tax"), n("fees"), n("tip"), n("discount"), (it["total"] as? Number)?.toLong(),
                (it["lines"] as? List<Map<String, Any?>>)?.mapNotNull { l ->
                    val text = l["text"] as? String ?: return@mapNotNull null
                    val cents = (l["cents"] as? Number)?.toLong() ?: return@mapNotNull null
                    val owner = l["owner"] as? String ?: return@mapNotNull null
                    OwnedLine(ReceiptLine(text, cents, (l["quantity"] as? Number)?.toInt() ?: 1, l["isModifier"] as? Boolean ?: false), owner)
                } ?: emptyList())
        }
    }
}

/** One person's order: what they typed, an optional price, then (from the receipt) their share. */
data class OrderEntry(
    val userId: String,
    val name: String,
    val text: String,
    /** What they think it costs, in cents. The receipt has the final say. */
    val priceCents: Long? = null,
    val note: String? = null,
    /** From the receipt: the lines that are theirs. */
    val lines: List<ReceiptLine> = emptyList(),
    /** What they owe the organizer, in cents (after the receipt is sent). */
    val shareCents: Long? = null,
    /** They tapped "I paid". */
    val paid: Boolean = false,
) {
    companion object {
        const val MAX_TEXT = 300
        const val MAX_NOTE = 120
    }
}

/** Dollars and cents. */
object Money {
    /** "$13.25", "13.25", "13", "13,25" → 1325; anything else → null. Negative only with a minus. */
    fun parse(text: String): Long? {
        val t = text.trim().replace(" ", "").replace("$", "")
        val m = Regex("^(-)?(\\d{1,5})(?:[.,](\\d{1,2}))?$").find(t) ?: return null
        val whole = m.groupValues[2].toLong()
        val frac = m.groupValues[3].let { if (it.isEmpty()) 0L else if (it.length == 1) it.toLong() * 10 else it.toLong() }
        val cents = whole * 100 + frac
        return if (m.groupValues[1] == "-") -cents else cents
    }

    /** 1325 → "$13.25", -250 → "-$2.50". */
    fun format(cents: Long): String {
        val sign = if (cents < 0) "-" else ""
        val a = abs(cents)
        return "$sign$${a / 100}.${(a % 100).toString().padStart(2, '0')}"
    }
}

/** A line from a receipt: an item, or a modifier ("+ Guac") that goes with the item above it. */
data class ReceiptLine(
    val text: String,
    val cents: Long,
    val quantity: Int = 1,
    val isModifier: Boolean = false,
)

/** What a receipt says: its item lines, and the amounts at the bottom. */
data class Receipt(
    val lines: List<ReceiptLine> = emptyList(),
    val subtotal: Long? = null,
    val tax: Long = 0,
    val fees: Long = 0,
    val tip: Long = 0,
    /** Discounts and promos, as a positive number. */
    val discount: Long = 0,
    val total: Long? = null,
) {
    val itemsCents: Long get() = lines.sumOf { it.cents }
    /** Tax, fees and tip, less any discount: what's split on top of the items. */
    val extras: Long get() = tax + fees + tip - discount
    /** What it should all add up to. */
    val expectedTotal: Long get() = itemsCents + extras
    /** The receipt's total, if it printed one, matches what was read. */
    val addsUp: Boolean get() = total == null || total == expectedTotal
}

/**
 * Reads receipt text (from the camera, a screenshot or an order email) into
 * lines and amounts. Line by line: a price at the end makes it an item until
 * the subtotal; "+ Guac", "Add cheese", "No beans" or an indented line goes
 * with the item above it; Tax, Tip, fees, discounts and Total are picked out
 * by name. Card, cash and change lines are skipped.
 */
object ReceiptParser {
    // A price at the end, maybe with a tax flag after it ("10.75 T", "3.50 F").
    private val PRICE = Regex("(-?)\\$?\\s?(\\d{1,3}(?:[.,]\\d{3}){1,2}[.,]\\d{2}|\\d{1,5}[.,]\\d{2})\\s*(?:[A-Z]{1,2})?\\s*$")
    private val QTY = Regex("^(\\d{1,2})\\s*(?:x|×|@)?\\s+(?=\\D)", RegexOption.IGNORE_CASE)
    // Whole words, so "Cashew Chicken" isn't read as cash.
    private val SKIP = listOf("visa", "mastercard", "amex", "discover card", "debit", "credit", "credits", "card #", "change due", "change",
        "cash", "cashier", "tendered", "auth", "authorization", "authorized", "approval", "approved", "payment", "payments", "paid",
        "acct", "account", "ref #", "transaction")
    private val MODIFIER_START = listOf("+", "add ", "extra ", "no ", "sub ", "w/ ", "with ", "side of ", "- ", "* ", "~ ")

    private enum class Kind { SUBTOTAL, TAX, TIP, FEE, DISCOUNT, TOTAL }

    // Above the subtotal, "tip", "bag" and the like only count when the whole line
    // is made of these words, so "Tri Tip Sandwich" and "Bag of Chips" stay food.
    private val TIP_WORDS = setOf("tip", "tips", "gratuity", "driver", "dasher", "courier", "shopper", "server", "staff", "crew", "team", "kitchen", "delivery", "service",
        "auto", "automatic", "added", "add", "additional", "optional", "your", "my", "for", "the", "to", "of", "party", "large", "group", "amount", "total")
    private val FEE_WORDS = setOf("delivery", "service", "bag", "bags", "small", "order", "charge", "charges", "paper", "plastic", "reusable", "carryout", "carry",
        "out", "takeout", "to", "go", "express", "priority", "standard")

    private fun kindOf(label: String, cents: Long, inSummary: Boolean): Kind? {
        val l = label.lowercase()
        fun has(pattern: String) = Regex(pattern).containsMatchIn(l)
        fun only(words: Set<String>) = inSummary || Regex("[a-z]+").findAll(l).all { it.value in words }
        return when {
            has("\\bsub\\s*-?\\s*total\\b") -> Kind.SUBTOTAL
            has("\\btotal\\b.*\\b(before|without|excl\\w*|pre)\\b.*\\btax|\\bpre-?\\s?tax\\b.*\\btotal\\b") -> Kind.SUBTOTAL
            has("\\btotal\\b.*\\b(incl\\w*|with|after)\\b.*\\btax") -> Kind.TOTAL
            has("\\b(tax|taxes|sales tax|hst|gst|vat)\\b") -> Kind.TAX
            has("\\b(tip|tips|gratuity)\\b") && only(TIP_WORDS) -> Kind.TIP
            has("\\b(discount|promo|coupon|savings)\\b") -> Kind.DISCOUNT
            has("\\boff\\b") && (inSummary || cents < 0 || has("\\d\\s*%?\\s*off\\b")) -> Kind.DISCOUNT
            has("\\b(fee|fees|surcharge)\\b") -> Kind.FEE
            has("\\b(delivery|service|bag|bags|small order)\\b") && only(FEE_WORDS) -> Kind.FEE
            has("\\b(total|amount due|balance due|grand total|order total)\\b") -> Kind.TOTAL
            else -> null
        }
    }

    fun parse(text: String): Receipt {
        val lines = mutableListOf<ReceiptLine>()
        var subtotal: Long? = null; var tax = 0L; var fees = 0L; var discount = 0L
        val tips = mutableListOf<Pair<Long, Boolean>>()   // cents, and whether it names a percentage
        val totals = mutableListOf<Long>()
        var inSummary = false
        for (raw in text.lines()) {
            if (raw.isBlank()) continue
            val indented = raw.startsWith("  ") || raw.startsWith("\t")
            val line = raw.trim()
            val priceMatch = PRICE.find(line)
            val label = (if (priceMatch != null) line.substring(0, priceMatch.range.first) else line).trim().trimEnd('.', ':', ' ')
            val lower = label.lowercase()
            if (SKIP.any { lower.startsWith(it) && lower.getOrNull(it.length)?.let { c -> c in 'a'..'z' } != true }) continue
            if (priceMatch == null) continue
            val cents = priceMatch.groupValues[2].filter { it in '0'..'9' }.toLong()   // always two decimals
                .let { if (priceMatch.groupValues[1] == "-") -it else it }
            val kind = kindOf(label, cents, inSummary)
            if (kind != null) {
                // A bag fee or a discount can sit between items; these end them.
                if (kind == Kind.SUBTOTAL || kind == Kind.TAX || kind == Kind.TOTAL) inSummary = true
                when (kind) {
                    Kind.SUBTOTAL -> subtotal = cents
                    Kind.TAX -> tax += cents
                    Kind.TIP -> if ("suggest" !in lower) tips += cents to ('%' in label)
                    Kind.FEE -> fees += cents
                    Kind.DISCOUNT -> discount += abs(cents)
                    Kind.TOTAL -> totals += cents
                }
                continue
            }
            if (inSummary || label.isEmpty()) continue
            // A line that's only a negative amount under an item: a discount on it.
            if (cents < 0) { discount += -cents; continue }
            val isModifier = lines.isNotEmpty() && (indented || MODIFIER_START.any { lower.startsWith(it) })
            val qty = if (isModifier) null else QTY.find(label)
            val name = (if (qty != null) label.substring(qty.range.last + 1) else label)
                .trimStart('+', '-', '*', '~', ' ').trim()
            if (name.isEmpty()) continue
            lines += ReceiptLine(name, cents, qty?.groupValues?.get(1)?.toInt()?.coerceIn(1, 99) ?: 1, isModifier)
        }
        // "18% … 20% … 22%" is a list of suggestions, not three tips.
        val suggested = tips.count { it.second } > 1
        val tip = tips.filterNot { suggested && it.second }.sumOf { it.first }
        val receipt = Receipt(lines, subtotal, tax, fees, tip, discount, null)
        // Some print one total before the tip and one after: take the one that fits.
        return receipt.copy(total = totals.firstOrNull { it == receipt.expectedTotal } ?: totals.firstOrNull())
    }
}

/**
 * Matches receipt lines to people's orders by their words, allowing the
 * shorthand receipts use ("CHKN BRTO BWL" is "chicken burrito bowl"). A
 * modifier goes with the item above it. A line nobody's order explains well
 * enough stays unmatched, for the organizer to assign.
 */
object ReceiptMatcher {
    private val STOP = setOf("a", "an", "the", "and", "with", "w", "of", "on", "no", "extra", "add", "side", "please", "pls",
        "my", "i", "want", "get", "large", "lg", "small", "sm", "medium", "md", "reg", "regular", "order")
    /** How sure a match must be (share of the line's words that the order explains). */
    const val THRESHOLD = 0.5

    fun words(text: String): List<String> =
        Text.normalize(text).split(' ').filter { it.isNotEmpty() && it !in STOP && it.any(Char::isLetter) }

    /** "chkn" fits "chicken" (same first letter, its letters in order); "veg" fits "veggie". */
    fun fits(short: String, long: String): Boolean {
        if (short == long) return true
        if (short.length < 2 || long.length < 2 || short[0] != long[0]) return false
        if (long.startsWith(short) && short.length >= 3) return true
        if (short.startsWith(long) && long.length >= 3) return true
        if (short.length >= long.length) return false
        var i = 0
        for (c in long) if (i < short.length && c == short[i]) i++
        return i == short.length && short.length >= 3
    }

    /** 0…1: how much of the line's wording this order explains. */
    fun score(line: String, order: String): Double {
        val lw = words(line).map { it.trimEnd('s') }
        val ow = words(order).map { it.trimEnd('s') }
        if (lw.isEmpty() || ow.isEmpty()) return 0.0
        val hits = lw.count { l -> ow.any { o -> fits(l, o) || fits(o, l) } }
        return hits.toDouble() / lw.size
    }

    /**
     * For each receipt line, the id of the order it belongs to, or null.
     * Lines are matched best-first; on a tie, the person with fewer matched
     * lines gets it, so two people who ordered the same bowl each get one.
     */
    fun match(lines: List<ReceiptLine>, orders: List<Pair<String, String>>): List<String?> {
        val result = MutableList<String?>(lines.size) { null }
        val count = mutableMapOf<String, Int>()
        val items = lines.indices.filter { !lines[it].isModifier }
        val scored = items.map { i -> i to orders.map { (id, text) -> id to score(lines[i].text, text) } }
            .sortedByDescending { (_, s) -> s.maxOfOrNull { it.second } ?: 0.0 }
        for ((i, scores) in scored) {
            val best = scores.maxOfOrNull { it.second } ?: 0.0
            if (best < THRESHOLD) continue
            val pick = scores.filter { abs(it.second - best) < 1e-9 }.minWith(compareBy({ count[it.first] ?: 0 }, { orders.indexOfFirst { o -> o.first == it.first } }))
            result[i] = pick.first
            count[pick.first] = (count[pick.first] ?: 0) + 1
        }
        // A modifier follows the item above it.
        var owner: String? = null
        for (i in lines.indices) {
            if (lines[i].isModifier) result[i] = owner else owner = result[i]
        }
        return result
    }
}

/** Splits a bill so everyone's shares add up to the receipt, to the cent. */
object BillSplit {
    /**
     * Each person's share: their items plus a part of [extras] (tax, fees and
     * tip, less discounts), by how much they ordered, or the same for
     * everyone with [even]. Leftover cents go to the largest orders, so the
     * shares always add up to items + extras exactly.
     */
    fun shares(itemCents: Map<String, Long>, extras: Long, even: Boolean = false): Map<String, Long> {
        val ids = itemCents.keys.sorted()
        if (ids.isEmpty()) return emptyMap()
        val itemsTotal = ids.sumOf { itemCents.getValue(it) }
        val weights = ids.map { if (even || itemsTotal <= 0) 1.0 else itemCents.getValue(it).toDouble() }
        val parts = spread(extras, weights)
        return ids.withIndex().associate { (i, id) -> id to itemCents.getValue(id) + parts[i] }
    }

    /** Splits [cents] by [weights] into whole cents that add up exactly (largest remainder). */
    fun spread(cents: Long, weights: List<Double>): List<Long> {
        val sum = weights.sum()
        if (weights.isEmpty()) return emptyList()
        if (sum <= 0) return spread(cents, weights.map { 1.0 })
        val raw = weights.map { cents * it / sum }
        val base = raw.map { if (cents >= 0) Math.floor(it).toLong() else Math.ceil(it).toLong() }.toMutableList()
        var left = cents - base.sum()
        val step = if (left >= 0) 1L else -1L
        // Largest remainders first; ties to the larger weight, then the earlier one.
        val order = raw.indices.sortedWith(compareByDescending<Int> { abs(raw[it] - base[it]) }.thenByDescending { weights[it] }.thenBy { it })
        var k = 0
        while (left != 0L && order.isNotEmpty()) {
            base[order[k % order.size]] += step
            left -= step
            k++
        }
        return base
    }

    /** Each person's items from the matched receipt; a line set to [EVERYONE] is shared evenly. */
    fun itemCents(lines: List<ReceiptLine>, owners: List<String?>, people: List<String>): Map<String, Long> {
        val out = people.associateWith { 0L }.toMutableMap()
        for ((i, line) in lines.withIndex()) {
            when (val who = owners.getOrNull(i)) {
                null -> {}
                EVERYONE -> spread(line.cents, people.map { 1.0 }).forEachIndexed { j, c -> out[people[j]] = out.getValue(people[j]) + c }
                else -> out[who] = (out[who] ?: 0L) + line.cents
            }
        }
        return out
    }

    /** An owner meaning "split this line with everyone". */
    const val EVERYONE = "*"
}

/** Links that open a payment app with the amount filled in (Tablewhere never handles money). */
object PayLinks {
    /** "@chip-m" or "chip-m" → "chip-m"; null if it isn't a plausible handle. */
    fun cleanHandle(raw: String?, prefix: Char): String? {
        val h = raw?.trim()?.trimStart(prefix, '@', '$')?.trim() ?: return null
        return h.takeIf { Regex("^[A-Za-z0-9_.-]{1,30}$").matches(it) }
    }

    fun venmo(handle: String, cents: Long, note: String): String {
        val amount = String.format(java.util.Locale.US, "%d.%02d", cents / 100, cents % 100)
        return "https://venmo.com/$handle?txn=pay&amount=$amount&note=${java.net.URLEncoder.encode(note, "UTF-8").replace("+", "%20")}"
    }

    fun cashApp(handle: String, cents: Long): String =
        "https://cash.app/$$handle/${String.format(java.util.Locale.US, "%d.%02d", cents / 100, cents % 100)}"
}

/** Money as Firestore stores it: whole cents in a Long. */
internal fun Double.toCents(): Long = (this * 100).roundToLong()

/** A piece of text the camera read, with its box (0–1, y down from the top). */
data class ReceiptPiece(val text: String, val minX: Double, val minY: Double, val height: Double) {
    val midY: Double get() = minY + height / 2
}

/**
 * Text recognition reads a receipt's name and its price as separate pieces.
 * This puts pieces on the same line back together, top to bottom, left to
 * right, so [ReceiptParser] sees "CHKN BOWL  10.75". Same as Swift `ReceiptRows`.
 */
object ReceiptRows {
    fun join(pieces: List<ReceiptPiece>): String {
        val kept = pieces.filter { it.text.isNotBlank() }
        if (kept.isEmpty()) return ""
        val heights = kept.map { it.height }.sorted()
        val tolerance = maxOf(heights[heights.size / 2] * 0.6, 0.002)
        val rows = mutableListOf<MutableList<ReceiptPiece>>()
        for (piece in kept.sortedBy { it.midY }) {
            val last = rows.lastOrNull()
            if (last != null && abs(piece.midY - last.first().midY) <= tolerance) last += piece else rows += mutableListOf(piece)
        }
        return rows.joinToString("\n") { row -> row.sortedBy { it.minX }.joinToString("  ") { it.text.trim() } }
    }
}
