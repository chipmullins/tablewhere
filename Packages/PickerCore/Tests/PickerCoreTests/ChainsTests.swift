import XCTest
@testable import PickerCore

final class ChainsTests: XCTestCase {
    private let list: Set<String> = ["olive garden", "texas roadhouse", "pho"]

    func testNamesOnTheList() {
        XCTAssertTrue(Chains.isChain("Olive Garden", in: list))
        XCTAssertTrue(Chains.isChain("Olive Garden Italian Restaurant", in: list))
        XCTAssertTrue(Chains.isChain("TEXAS ROADHOUSE", in: list))
        XCTAssertFalse(Chains.isChain("Olive Tree Grill", in: list))
        XCTAssertFalse(Chains.isChain("Garden Olive", in: list))
    }

    func testShortWordsAreOnlyWholeNames() {
        // "Pho" alone is a chain on this list; "Pho Saigon" is someone's own place.
        XCTAssertTrue(Chains.isChain("Pho", in: list))
        XCTAssertFalse(Chains.isChain("Pho Saigon", in: list))
    }

    func testFastFoodChainsWithoutTheList() {
        XCTAssertTrue(Chains.isChain("McDonald's", in: []))
        XCTAssertTrue(Chains.isChain("Chipotle Mexican Grill", in: []))
        // Calls itself fast food, but it's one local place.
        XCTAssertFalse(Chains.isChain("Grimes's Fast Food", in: []))
        XCTAssertFalse(Chains.isChain("Sora Ramen", in: []))
    }

    func testParse() {
        let data = Data(#"{"v":1,"names":["olive garden","Chuy's","ab"]}"#.utf8)
        XCTAssertEqual(Chains.parse(data), ["olive garden", "chuys"])
        XCTAssertNil(Chains.parse(Data(#"{"v":2,"names":[]}"#.utf8)))
        XCTAssertNil(Chains.parse(Data("nope".utf8)))
    }

    func testLocalOnlyRule() {
        func place(_ name: String) -> Place {
            Place(id: name, name: name, category: "Restaurant", latitude: 0, longitude: 0, distanceMeters: 100)
        }
        Chains.names = list
        defer { Chains.names = [] }
        let places = [place("Olive Garden"), place("Sora Ramen"), place("Taco Bell")]
        let kept = Randomizer.eligible(places, rules: .init(localOnly: true))
        XCTAssertEqual(kept.map(\.name), ["Sora Ramen"])
    }

    func testGroupFilter() {
        Chains.names = list
        defer { Chains.names = [] }
        let local = GroupFilters(localOnly: true)
        XCTAssertTrue(local.isActive)
        XCTAssertEqual(local.rule(name: "Olive Garden", category: "Italian"), "local spots only")
        XCTAssertNil(local.rule(name: "Sora Ramen", category: "Ramen"))
        XCTAssertEqual(local.summary, "Local spots only in this group")
        XCTAssertEqual(GroupFilters(noFastFood: true, localOnly: true).summary, "Local spots only, no fast food in this group")
        XCTAssertEqual(GroupFilters(noFastFood: true, noCoffeeSweets: true).summary, "No fast food or coffee & sweets in this group")
    }

    func testReasonPill() {
        let reasons = PickReasons.solo(name: "Sora Ramen", category: "Ramen", onFavorites: false, onToTry: false,
                                       cuisines: [], diet: .none, noFastFood: true, localOnly: true, poolSize: 12)
        XCTAssertEqual(reasons.map(\.text), ["Local spot, like you asked", "Out of 12 places"])
    }

    /// The big chains are built in, so they're out even with no chains.json.
    func testBuiltInChainsNeedNoList() {
        XCTAssertTrue(Chains.isChain("Chili's", in: []))
        XCTAssertTrue(Chains.isChain("Chili’s Grill & Bar", in: []))
        XCTAssertTrue(Chains.isChain("Chili‘s Grill & Bar", in: []))
        XCTAssertTrue(Chains.isChain("CHILI'S GRILL AND BAR", in: []))
        XCTAssertTrue(Chains.isChain("Applebee's Grill + Bar", in: []))
        XCTAssertTrue(Chains.isChain("Olive Garden Italian Restaurant", in: []))
        XCTAssertTrue(Chains.isChain("The Cheesecake Factory", in: []))
        XCTAssertTrue(Chains.isChain("P.F. Chang's", in: []))
        XCTAssertTrue(Chains.isChain("TGI Fridays", in: []))
        XCTAssertTrue(Chains.isChain("Cracker Barrel Old Country Store", in: []))
        XCTAssertTrue(Chains.isChain("O'Charley's Restaurant & Bar", in: []))
        XCTAssertTrue(Chains.isChain("Chuy’s", in: []))
        XCTAssertTrue(Chains.isChain("Starbucks", in: []))
        XCTAssertTrue(Chains.isChain("McDonald's", in: []))
        XCTAssertFalse(Chains.isChain("Chili Pepper Cantina", in: []))
        XCTAssertFalse(Chains.isChain("Malone's", in: []))
        XCTAssertFalse(Chains.isChain("Ramsey's Diner", in: []))
        XCTAssertFalse(Chains.isChain("Village Inn Pizza", in: []))
        XCTAssertFalse(Chains.isChain("Olive Tree Grill", in: []))
        XCTAssertFalse(Chains.isChain("The Red Mile", in: []))
        XCTAssertFalse(Chains.isChain("Carson's Food & Drink", in: []))
    }

    func testAccentsAndTheDontMatter() {
        XCTAssertTrue(Chains.isChain("Café Rio Mexican Grill", in: ["cafe rio"]))
        XCTAssertEqual(Chains.parse(Data(#"{"v":1,"names":["The Rustic","Café Rio"]}"#.utf8)), ["rustic", "cafe rio"])
    }
}
