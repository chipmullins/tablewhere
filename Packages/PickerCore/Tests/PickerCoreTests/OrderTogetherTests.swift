import XCTest
@testable import PickerCore

final class OrderTogetherTests: XCTestCase {
    private let receiptText = """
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
    """

    func testMoney() {
        XCTAssertEqual(Money.parse("$13.25"), 1325)
        XCTAssertEqual(Money.parse("13"), 1300)
        XCTAssertEqual(Money.parse("13.5"), 1350)
        XCTAssertEqual(Money.parse("13,25"), 1325)
        XCTAssertEqual(Money.parse("-2.50"), -250)
        XCTAssertNil(Money.parse("thirteen"))
        XCTAssertNil(Money.parse(""))
        XCTAssertEqual(Money.format(1325), "$13.25")
        XCTAssertEqual(Money.format(5), "$0.05")
        XCTAssertEqual(Money.format(-250), "-$2.50")
    }

    func testParsesTheReceipt() {
        let r = ReceiptParser.parse(receiptText)
        XCTAssertEqual(r.lines.map(\.text), ["CHKN BRTO BWL", "GUAC", "VEG TACO", "STK QUESADILLA", "CARNE ASADA BWL", "CHIPS/SALSA", "LG QUESO"])
        XCTAssertTrue(r.lines[1].isModifier)
        XCTAssertEqual(r.lines[2].quantity, 3)
        XCTAssertEqual(r.itemsCents, 5850)
        XCTAssertEqual(r.tax, 351); XCTAssertEqual(r.fees, 299); XCTAssertEqual(r.tip, 900)
        XCTAssertEqual(r.total, 7400)
        XCTAssertTrue(r.addsUp)
    }

    func testParsesAnOrderEmail() {
        let r = ReceiptParser.parse("""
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
        """)
        XCTAssertEqual(r.lines.map(\.text), ["Pad Thai", "Add shrimp", "Spring Rolls"])
        XCTAssertTrue(r.lines[1].isModifier)
        XCTAssertEqual(r.lines[2].quantity, 2)
        XCTAssertEqual(r.fees, 624); XCTAssertEqual(r.discount, 500); XCTAssertEqual(r.tax, 175); XCTAssertEqual(r.tip, 400)
        XCTAssertTrue(r.addsUp)
    }

    func testTaxFlagsAndLowercase() {
        let r = ReceiptParser.parse("cheeseburger 9.50 T\nfries $ 3.25 T\nsubtotal 12.75\nsales tax 0.77\ntotal 13.52")
        XCTAssertEqual(r.lines.map(\.text), ["cheeseburger", "fries"])
        XCTAssertTrue(r.addsUp)
    }

    func testMatchesLinesToPeople() {
        let r = ReceiptParser.parse(receiptText)
        let orders = [("sam", "Chicken burrito bowl, no beans, extra guac"), ("priya", "3 veggie tacos, mild"),
                      ("marcus", "Steak quesadilla"), ("dana", "Large queso"), ("chip", "Carne asada bowl")]
            .map { (id: $0.0, text: $0.1) }
        XCTAssertEqual(ReceiptMatcher.match(r.lines, orders: orders), ["sam", "sam", "priya", "marcus", "chip", nil, "dana"])
    }

    func testTwoPeopleSameThing() {
        let lines = [ReceiptLine(text: "CHKN BOWL", cents: 1000), ReceiptLine(text: "CHKN BOWL", cents: 1000)]
        let owners = ReceiptMatcher.match(lines, orders: [(id: "a", text: "chicken bowl"), (id: "b", text: "Chicken bowl please")])
        XCTAssertEqual(Set(owners.compactMap { $0 }), ["a", "b"])
    }

    func testSplitAddsUpExactly() {
        let items = ["sam": 1325, "priya": 1100, "marcus": 1225, "dana": 950, "chip": 1250]
        let shares = BillSplit.shares(itemCents: items, extras: 351 + 299 + 900)
        XCTAssertEqual(shares.values.reduce(0, +), 7400)
        XCTAssertEqual(shares["sam"], 1676)
        let even = BillSplit.shares(itemCents: items, extras: 1001, evenly: true)
        XCTAssertEqual(even.values.reduce(0, +), 5850 + 1001)
    }

    func testDiscountAndSharedLine() {
        let shares = BillSplit.shares(itemCents: ["a": 1000, "b": 500], extras: -300)
        XCTAssertEqual(shares, ["a": 800, "b": 400])
        let lines = [ReceiptLine(text: "BOWL", cents: 1000), ReceiptLine(text: "CHIPS", cents: 350)]
        let items = BillSplit.itemCents(lines: lines, owners: ["a", BillSplit.everyone], people: ["a", "b", "c"])
        XCTAssertEqual(items.values.reduce(0, +), 1350)
        XCTAssertEqual(items["a"], 1117)
    }

    func testRowsFromCameraPieces() {
        let pieces = [
            ReceiptPiece(text: "10.75", minX: 0.8, minY: 0.301, height: 0.02),
            ReceiptPiece(text: "CHKN BRTO BWL", minX: 0.1, minY: 0.30, height: 0.02),
            ReceiptPiece(text: "TOTAL", minX: 0.1, minY: 0.50, height: 0.02),
            ReceiptPiece(text: "10.75", minX: 0.8, minY: 0.503, height: 0.021),
        ]
        XCTAssertEqual(ReceiptRows.join(pieces), "CHKN BRTO BWL  10.75\nTOTAL  10.75")
        let r = ReceiptParser.parse(ReceiptRows.join(pieces))
        XCTAssertEqual(r.lines.map(\.text), ["CHKN BRTO BWL"])
        XCTAssertEqual(r.total, 1075)
    }

    func testFoodThatSoundsLikeAPayment() {
        let r = ReceiptParser.parse("Cashew Chicken 13.50\nTri Tip Sandwich 14.00\nBag of Chips 2.00\nDelivery Special Pizza 9.00\nKick Off Platter 20.00\nTax 1.00\nTotal 59.50")
        XCTAssertEqual(r.lines.map(\.cents), [1350, 1400, 200, 900, 2000])
        XCTAssertEqual([r.tax, r.tip, r.fees, r.discount, r.total], [100, 0, 0, 0, 5950])
    }

    func testRealPaymentLinesStillSkipped() {
        let r = ReceiptParser.parse("Burger 10.00\nTax 0.60\nTotal 10.60\nCash 20.00\nVISA1234 10.60\nChange 9.40")
        XCTAssertEqual(r.lines.map(\.cents), [1000])
        XCTAssertEqual([r.tax, r.tip, r.fees, r.discount, r.total], [60, 0, 0, 0, 1060])
    }

    func testBagFeeAndDiscountBetweenItems() {
        let r = ReceiptParser.parse("Paper Bag 0.10\nBurger 10.00\n20% off 2.00\nFries 3.00\nTotal 11.10")
        XCTAssertEqual(r.lines.map(\.cents), [1000, 300])
        XCTAssertEqual([r.tax, r.tip, r.fees, r.discount, r.total], [0, 0, 10, 200, 1110])
    }

    func testSuggestedTipsArentAdded() {
        let r = ReceiptParser.parse("Burger 10.00\nTax 0.60\nTotal 10.60\n18% Tip 1.80\n20% Tip 2.00\n22% Tip 2.20")
        XCTAssertEqual(r.lines.map(\.cents), [1000])
        XCTAssertEqual([r.tax, r.tip, r.fees, r.discount, r.total], [60, 0, 0, 0, 1060])
    }

    func testOnePercentageTipCounts() {
        let r = ReceiptParser.parse("Burger 10.00\nGratuity (18%) 1.80\nTotal 11.80")
        XCTAssertEqual(r.lines.map(\.cents), [1000])
        XCTAssertEqual([r.tax, r.tip, r.fees, r.discount, r.total], [0, 180, 0, 0, 1180])
    }

    func testTotalAfterTheTip() {
        let r = ReceiptParser.parse("Burger 10.00\nTotal before tax 10.00\nTax 0.60\nTotal 10.60\nTip 2.00\nTotal 12.60")
        XCTAssertEqual(r.lines.map(\.cents), [1000])
        XCTAssertEqual([r.tax, r.tip, r.fees, r.discount, r.total], [60, 200, 0, 0, 1260])
    }

    func testThousands() {
        let r = ReceiptParser.parse("Catering 1,150.00\nTax 69.00\nTotal $1,219.00")
        XCTAssertEqual(r.lines.map(\.cents), [115000])
        XCTAssertEqual([r.tax, r.tip, r.fees, r.discount, r.total], [6900, 0, 0, 0, 121900])
    }

    func testSavedReceiptRoundTrip() throws {
        let r = Receipt(lines: [ReceiptLine(text: "BOWL", cents: 1000), ReceiptLine(text: "GUAC", cents: 250, isModifier: true),
                                ReceiptLine(text: "CHIPS", cents: 350), ReceiptLine(text: "TACO", cents: 400)],
                        tax: 100, fees: 50, tip: 200, total: 2350)
        let owners: [String?] = ["sam", "sam", BillSplit.everyone, "chip"]
        let saved = SavedReceipt(receipt: r, owners: owners, ordersHeld: ["sam"])
        XCTAssertEqual(saved.lines.map(\.text), ["CHIPS", "TACO"])
        let back = try JSONDecoder().decode(SavedReceipt.self, from: JSONEncoder().encode(saved))
        let (rebuilt, o) = back.rebuilt(orders: [(id: "sam", lines: Array(r.lines.prefix(2)))])
        XCTAssertEqual(rebuilt.expectedTotal, r.expectedTotal)
        XCTAssertEqual(o, ["sam", "sam", BillSplit.everyone, "chip"])
        XCTAssertTrue(rebuilt.addsUp)
        let info = try JSONDecoder().decode(OrderInfo.self, from: JSONEncoder().encode(OrderInfo(covered: true, receipt: saved)))
        XCTAssertTrue(info.covered)
    }

    func testPayLinks() {
        XCTAssertEqual(PayLinks.cleanHandle("@chip-m", prefix: "@"), "chip-m")
        XCTAssertEqual(PayLinks.cleanHandle("$chipm", prefix: "$"), "chipm")
        XCTAssertNil(PayLinks.cleanHandle("no spaces allowed", prefix: "@"))
        XCTAssertEqual(PayLinks.cashApp(handle: "chipm", cents: 1676)?.absoluteString, "https://cash.app/$chipm/16.76")
        XCTAssertEqual(PayLinks.venmo(handle: "chip-m", cents: 1676, note: "Lunch")?.absoluteString,
                       "https://venmo.com/chip-m?txn=pay&amount=16.76&note=Lunch")
    }
}
