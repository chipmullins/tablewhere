import XCTest
@testable import PickerCore

final class PlaceNameMatchTests: XCTestCase {
    func testSameRestaurant() {
        XCTAssertTrue(PlaceNameMatch.same("McDonald's", "McDonalds"))
        XCTAssertTrue(PlaceNameMatch.same("Sam’s Diner", "Sams Diner"))
        XCTAssertTrue(PlaceNameMatch.same("The Sora Ramen", "Sora Ramen"))
        XCTAssertTrue(PlaceNameMatch.same("Sora Ramen", "Sora Ramen - Hamburg"))
        XCTAssertTrue(PlaceNameMatch.same("Café Pasta & Co", "Cafe Pasta and Co"))
    }

    func testDifferentRestaurant() {
        XCTAssertFalse(PlaceNameMatch.same("Taco", "Taco Bell"))
        XCTAssertFalse(PlaceNameMatch.same("Sora Ramen", "Sorakaze Ramen"))
        XCTAssertFalse(PlaceNameMatch.same("Five Guys", "Five Below"))
        XCTAssertFalse(PlaceNameMatch.same("", "Five Guys"))
    }
}
