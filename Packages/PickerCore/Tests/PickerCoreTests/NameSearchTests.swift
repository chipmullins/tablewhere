import XCTest
@testable import PickerCore

/// Same cases as Kotlin `NameSearchTests`.
final class NameSearchTests: XCTestCase {
    private let names = ["Carrabba's Italian Grill", "Chipotle", "Qdoba Mexican Eats", "Taco Bell", "Wild Eggs",
                         "Ramsey's Diner", "Goodfellas Pizzeria", "Sake Bar", "Tony's", "Mexican Resturant"]

    private func place(_ name: String, miles: Double) -> Place {
        Place(name: name, category: "Restaurant", latitude: 38 + miles / 69, longitude: -84.5,
              distanceMeters: miles * Place.metersPerMile)
    }

    func testMatches() {
        XCTAssertTrue(NameSearch.matches("P.F. Chang's China Bistro", query: "pf changs"))
        XCTAssertTrue(NameSearch.matches("Raising Cane's", query: "cane"))
        XCTAssertTrue(NameSearch.matches("Buffalo Wild Wings", query: "buffalo wings"))
        XCTAssertTrue(NameSearch.matches("Malone's", query: "malones restaurant near me"))
        XCTAssertFalse(NameSearch.matches("Carrabba's", query: "carabas"))
    }

    func testCravings() {
        XCTAssertTrue(NameSearch.isCraving("late night tacos"))
        XCTAssertFalse(NameSearch.isCraving("taco bell"))
    }

    func testRespell() {
        let cases = [("carabas", "carrabbas"), ("chipolte", "chipotle"), ("qudoba", "qdoba"), ("tachbell", "taco bell"),
                     ("wild egs", "wild eggs"), ("ramsys", "ramseys"), ("goodfellows", "goodfellas")]
        for (typed, meant) in cases {
            XCTAssertEqual(NameSearch.respell(typed, names: names), .init(query: meant, isName: true), typed)
        }
        XCTAssertEqual(NameSearch.respell("piza", names: names), .init(query: "pizza", isName: false))
        XCTAssertEqual(NameSearch.respell("mexcian resturant", names: names), .init(query: "mexican restaurant", isName: false))
    }

    func testRespellLeavesRealWordsAlone() {
        for typed in ["tonys", "wild eggs", "sidebar", "birthday", "bw3"] {
            XCTAssertNil(NameSearch.respell(typed, names: names), typed)
        }
    }

    func testRank() {
        let places = [place("Steak Corner", miles: 0.2), place("Malones Express", miles: 1), place("Malons", miles: 2), place("Malone's", miles: 4)]
        XCTAssertEqual(NameSearch.rank(places, query: "malones").map(\.name), ["Malones Express", "Malone's", "Malons", "Steak Corner"])
        XCTAssertEqual(NameSearch.rank([place("Joe's", miles: 1), place("Pizza Hut", miles: 2)], query: "pizza").map(\.name), ["Joe's", "Pizza Hut"])
    }

    func testNeedsSpelling() {
        XCTAssertTrue(NameSearch.needsSpelling([], query: "carabas"))
        XCTAssertTrue(NameSearch.needsSpelling([place("Car Bar", miles: 1)], query: "carabas"))
        XCTAssertFalse(NameSearch.needsSpelling([place("Carrabba's", miles: 1)], query: "carabas"))
        XCTAssertFalse(NameSearch.needsSpelling([], query: "tacos"))
        XCTAssertFalse(NameSearch.needsSpelling([], query: "bw3"))
    }

    func testDropFarOff() {
        XCTAssertEqual(NameSearch.dropFarOff([place("A", miles: 3), place("B", miles: 60)]).map(\.name), ["A"])
        XCTAssertEqual(NameSearch.dropFarOff([place("B", miles: 60)]).map(\.name), ["B"])
    }
}
