import XCTest
@testable import PickerCore

/// Same cases as tools/fsq/test.mjs.
final class CuisineMatchTests: XCTestCase {
    func testStrength() {
        XCTAssertEqual(CuisineMatch.strength("McDonald's", "McDonalds"), .name)
        XCTAssertEqual(CuisineMatch.strength("Joe's Grill", "Joe's"), .name)
        XCTAssertEqual(CuisineMatch.strength("Chick-fil-A", "Chick-fil-A Hamburg Pavilion"), .name)
        XCTAssertEqual(CuisineMatch.strength("Sav's Grill & West African Cuisine", "Sav's West African Grill"), .fuzzy)
        XCTAssertNil(CuisineMatch.strength("Five Guys", "Five Below"))
        XCTAssertNil(CuisineMatch.strength("Taco Bell", "Taco Tico"))
        XCTAssertNil(CuisineMatch.strength("Joe's Pizza", "Joe's Grill"))
    }

    func testBestMatch() {
        let lat = 38.04, lon = -84.5
        func off(_ m: Double) -> Double { lat + m / 111_320 }
        let fsq = [
            FoursquarePlace(name: "Sora Ramen", latitude: off(40), longitude: lon, label: "Ramen", fastFood: false),
            FoursquarePlace(name: "Sora Ramen", latitude: off(400), longitude: lon, label: "Ramen", fastFood: false),
            FoursquarePlace(name: "Sorakaze", latitude: off(5), longitude: lon, label: nil, fastFood: false),
            FoursquarePlace(name: "Sora Ramen Noodle Bar", latitude: off(10), longitude: lon, label: "Ramen", fastFood: false),
        ]
        XCTAssertEqual(CuisineMatch.bestMatch(name: "Sora Ramen", latitude: lat, longitude: lon, in: fsq)?.name, "Sora Ramen Noodle Bar")
        XCTAssertNil(CuisineMatch.bestMatch(name: "Kizuna Sushi", latitude: lat, longitude: lon, in: fsq))
        let far = [FoursquarePlace(name: "Sav's Grill & West African Cuisine", latitude: off(100), longitude: lon, label: nil, fastFood: false)]
        XCTAssertNil(CuisineMatch.bestMatch(name: "Sav's West African Grill", latitude: lat, longitude: lon, in: far))
        XCTAssertEqual(FoursquareGrid(fsq).near(latitude: lat, longitude: lon).count, 4)
    }

    func testRelabel() {
        func fsq(_ label: String?, fast: Bool = false) -> FoursquarePlace {
            FoursquarePlace(name: "x", latitude: 0, longitude: 0, label: label, fastFood: fast)
        }
        XCTAssertEqual(CuisineMatch.relabel(name: "Bella Notte", category: "Restaurant", match: fsq("Italian")), "Italian")
        XCTAssertNil(CuisineMatch.relabel(name: "Bella Pizza", category: "Pizza", match: fsq("Italian")))
        XCTAssertEqual(CuisineMatch.relabel(name: "Bella Notte", category: "Chicken", match: fsq("Italian")), "Italian")
        XCTAssertNil(CuisineMatch.relabel(name: "Goodfellas Pizzeria", category: "Pizza", match: fsq("Italian")))
        XCTAssertNil(CuisineMatch.relabel(name: "Blue Door", category: "Café", match: fsq("Breakfast")))
        XCTAssertNil(CuisineMatch.relabel(name: "Plain", category: "Vegan", match: fsq("Thai")))
        XCTAssertEqual(CuisineMatch.relabel(name: "Golden Buffet", category: "Buffet", match: fsq("Chinese")), "Chinese")
        XCTAssertEqual(CuisineMatch.relabel(name: "Speedy Joe's", category: "Restaurant", match: fsq("Burgers", fast: true)), "Fast food")
        XCTAssertEqual(CuisineMatch.relabel(name: "Taco Bell", category: "Fast food", match: fsq("Mexican", fast: true)), "Mexican")
        XCTAssertNil(CuisineMatch.relabel(name: "Grimes's Fast Food Restaurant", category: "Fast food", match: fsq("Latin")))
        XCTAssertEqual(CuisineMatch.relabel(name: "Grimes's Fast Food Restaurant", category: "Restaurant", match: fsq("Latin")), "Fast food")
        XCTAssertNil(CuisineMatch.relabel(name: "Plain", category: "Restaurant", match: fsq(nil)))
        XCTAssertNil(CuisineMatch.relabel(name: "Plain", category: "Restaurant", match: nil))
    }

    func testTileKeys() {
        XCTAssertEqual(CuisineMatch.tileKeys(south: 38.01, west: -84.52, north: 38.12, east: -84.49),
                       ["380_-846", "380_-845", "381_-846", "381_-845"])
    }
}
