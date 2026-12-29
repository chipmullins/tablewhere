import XCTest
@testable import PickerCore

final class BarsAndLimitTests: XCTestCase {
    private func place(_ name: String, _ category: String) -> Place {
        Place(name: name, category: category, latitude: 38.04, longitude: -84.5, distanceMeters: 100)
    }
    private let area = GroupArea(name: "Lexington, KY", latitude: 38.0406, longitude: -84.5037)

    func testBarsHiddenUntilTurnedOn() {
        let places = [place("Sora Ramen", "Ramen"), place("West Sixth Taproom", Bars.label)]
        XCTAssertEqual(Randomizer.eligible(places, rules: .init()).map(\.name), ["Sora Ramen"])
        XCTAssertEqual(Randomizer.eligible(places, rules: .init(includeBars: true)).count, 2)
    }

    func testLeftOutNightlife() {
        XCTAssertTrue(Bars.isLeftOut(name: "Deja Vu Gentlemen's Club"))
        XCTAssertTrue(Bars.isLeftOut(name: "Cloud 9 Hookah Lounge"))
        XCTAssertFalse(Bars.isLeftOut(name: "Country Boy Brewing"))
        XCTAssertFalse(Bars.isLeftOut(name: "Adultery Tacos"))
    }

    func testDistanceRule() {
        let five = GroupFilters(maxMiles: 5)
        XCTAssertNil(five.distanceRule(latitude: 38.05, longitude: -84.50, area: area))
        XCTAssertEqual(five.distanceRule(latitude: 38.25, longitude: -84.50, area: area), "over 5 mi away")
        XCTAssertNil(GroupFilters().distanceRule(latitude: 40, longitude: -80, area: area))
        XCTAssertNil(five.distanceRule(latitude: 40, longitude: -80, area: nil))
    }

    func testBoxHoldsTheCircle() {
        let box = GroupFilters.box(around: area, miles: 10)
        let north = area.latitude + 10 / 69.0
        XCTAssertLessThanOrEqual(north, box["maxLat"]! + 1e-9)
        XCTAssertGreaterThan(area.latitude + 11 / 69.0, box["maxLat"]!)
        XCTAssertEqual(GroupFilters.miles(area.latitude, area.longitude, north, area.longitude), 10, accuracy: 0.1)
    }

    func testSummariesAndFlags() {
        XCTAssertEqual(GroupFilters(allowBars: true).summary, "Bars included in this group")
        XCTAssertEqual(GroupFilters(maxMiles: 5).summary, "Picks within 5 mi in this group")
        XCTAssertEqual(GroupFilters(noFastFood: true, allowBars: true, maxMiles: 5).summary,
                       "No fast food in this group · within 5 mi · bars included")
        XCTAssertFalse(GroupFilters(allowBars: true).isActive)
        XCTAssertTrue(GroupFilters(allowBars: true).isSet)
        XCTAssertTrue(GroupFilters(maxMiles: 2).isActive)
    }

    func testFiltersDecodeOldAndNew() throws {
        let old = try JSONDecoder().decode(GroupFilters.self, from: Data(#"{"noFastFood":true}"#.utf8))
        XCTAssertEqual(old, GroupFilters(noFastFood: true))
        let new = try JSONDecoder().decode(GroupFilters.self, from: Data(#"{"bars":true,"maxMiles":5,"box":{"minLat":1}}"#.utf8))
        XCTAssertEqual(new, GroupFilters(allowBars: true, maxMiles: 5))
    }
}
