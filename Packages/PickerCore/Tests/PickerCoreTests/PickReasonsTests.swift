import XCTest
@testable import PickerCore

final class PickReasonsTests: XCTestCase {
    private func option(_ name: String, by: String = "Sam") -> GroupOption {
        GroupOption(place: Place(name: name, category: "Restaurant", latitude: 38, longitude: -84.5, distanceMeters: 0), addedBy: by)
    }

    private func session(_ mode: GroupMode, _ options: [GroupOption], surprise: Bool? = nil, filters: GroupFilters? = nil) -> GroupSession {
        GroupSession(id: "s1", title: "Dinner", joinCode: "ABC123", createdBy: "owner", createdByName: "Chip",
                     mode: mode, options: options, surprise: surprise, groupFilters: filters)
    }

    func testSoloListsFiltersAndPool() {
        let reasons = PickReasons.solo(name: "Siam Garden", category: "Thai", onFavorites: true, onToTry: false,
                                       cuisines: [.thai], diet: .none, noFastFood: false, poolSize: 24)
        XCTAssertEqual(reasons.map(\.text), ["One of your favorites", "Thai, like you asked", "Out of 24 places"])
        XCTAssertEqual(reasons.first?.icon, .heart)
    }

    func testSoloKeepsThreeMostMeaningful() {
        let reasons = PickReasons.solo(name: "Siam Garden", category: "Thai", onFavorites: false, onToTry: true,
                                       cuisines: [.thai], diet: .vegan, noFastFood: true, poolSize: 24)
        XCTAssertEqual(reasons.map(\.text), ["On your To try list", "Thai, like you asked", "Fits your vegan filter"])
    }

    func testSoloSaysNothingItCantBackUp() {
        XCTAssertTrue(PickReasons.solo(name: "Siam Garden", category: "Thai", onFavorites: false, onToTry: false,
                                       cuisines: [], diet: .none, noFastFood: false, poolSize: 1).isEmpty)
        XCTAssertTrue(PickReasons.solo(name: "Siam Garden", category: "Thai", onFavorites: false, onToTry: false,
                                       cuisines: [.mexican], diet: .none, noFastFood: false, poolSize: 1).isEmpty)
    }

    func testGroupReasons() {
        let a = option("Ramsey's"), b = option("Sora")
        XCTAssertEqual(PickReasons.group(session(.vote, [a, b], filters: GroupFilters(noFastFood: true)), winner: a, votes: 3, totalVotes: 4).map(\.text),
                       ["3 of 4 votes", "Fits the group’s filters"])
        XCTAssertEqual(PickReasons.group(session(.spin, [a, b]), winner: a, votes: 0, totalVotes: 0).map(\.text),
                       ["Sam’s pick", "Out of 2 places"])
        XCTAssertEqual(PickReasons.group(session(.spin, [a, b], surprise: true), winner: a, votes: 0, totalVotes: 0).map(\.text),
                       ["Out of 2 places nearby"])
        XCTAssertTrue(PickReasons.group(session(.plan, [a]), winner: a, votes: 0, totalVotes: 0).isEmpty)
        XCTAssertEqual(PickReasons.group(session(.vote, [a]), winner: a, votes: 1, totalVotes: 1).map(\.text), ["1 of 1 vote"])
    }
}
