import XCTest
@testable import PickerCore

final class PotluckTests: XCTestCase {

    private func item(_ name: String, _ minute: Double, claimedBy: String? = nil,
                      status: PotluckItem.Status = .needed, extra: Bool = false) -> PotluckItem {
        PotluckItem(id: name, name: name, addedBy: "Chip", addedByID: extra ? (claimedBy ?? "g") : "host",
                    claimedBy: claimedBy, claimedByID: claimedBy.map { "uid-\($0)" },
                    status: status, extra: extra,
                    createdAt: Date(timeIntervalSince1970: minute * 60))
    }

    private var board: PotluckBoard {
        PotluckBoard([
            item("Rolls", 7),
            item("Turkey", 1, claimedBy: "Chip"),
            item("Mac & cheese", 3, claimedBy: "Jess"),
            item("Apple pie", 6),
            item("Ice", 9, claimedBy: "Sam", status: .notNeeded),
            item("Deviled eggs", 10, claimedBy: "Rob", extra: true),
            item("Drinks", 8),
            item("Mashed potatoes", 4, claimedBy: "Ana"),
        ])
    }

    func testSectionsKeepTheHostsOrder() {
        XCTAssertEqual(board.stillNeeded.map(\.name), ["Apple pie", "Rolls", "Drinks"])
        XCTAssertEqual(board.bringing.map(\.name), ["Turkey", "Mac & cheese", "Mashed potatoes", "Deviled eggs"])
        XCTAssertEqual(board.notNeeded.map(\.name), ["Ice"])
    }

    func testProgressCountsTheListOnly() {
        // Extras and what's not needed don't count.
        XCTAssertEqual(board.listed.count, 6)
        XCTAssertEqual(board.claimedCount, 3)
        XCTAssertEqual(board.progressLine, "3 of 6 claimed")
        XCTAssertEqual(board.neededLine, "3 still needed")
        XCTAssertEqual(board.progress, 0.5, accuracy: 0.001)
    }

    func testEverythingClaimedAndEmpty() {
        let done = PotluckBoard([item("Turkey", 1, claimedBy: "Chip")])
        XCTAssertEqual(done.progressLine, "Everything’s claimed")
        XCTAssertNil(done.neededLine)
        XCTAssertNil(PotluckBoard([]).progressLine)
        XCTAssertEqual(PotluckBoard([]).progress, 1)
    }

    func testDuplicatesIgnoreCaseAndAmpersands() {
        XCTAssertEqual(board.duplicate(of: "mac and CHEESE")?.name, "Mac & cheese")
        XCTAssertEqual(board.duplicate(of: "  Apple Pie ")?.name, "Apple pie")
        XCTAssertNil(board.duplicate(of: "Pecan pie"))
        // Not needed anymore isn't a duplicate.
        XCTAssertNil(board.duplicate(of: "Ice"))
        // Renaming an item doesn't clash with itself.
        XCTAssertNil(board.duplicate(of: "Rolls", excluding: "Rolls"))
    }

    func testMine() {
        XCTAssertEqual(board.mine("uid-Jess").map(\.name), ["Mac & cheese"])
        XCTAssertEqual(board.mine("uid-Rob").map(\.name), ["Deviled eggs"])
        XCTAssertTrue(board.mine("uid-Sam").isEmpty)  // Ice isn't needed anymore
    }

    func testSuggestionsSkipWhatsListed() {
        let picks = board.suggestions(limit: 20)
        XCTAssertFalse(picks.contains("Turkey"))
        XCTAssertFalse(picks.contains("Mac & cheese"))
        XCTAssertFalse(picks.contains("Ice"))
        XCTAssertTrue(picks.contains("Stuffing"))
    }

    func testCleanName() {
        XCTAssertEqual(PotluckItem.cleanName("  Green bean\ncasserole "), "Green bean casserole")
        XCTAssertEqual(PotluckItem.cleanName(String(repeating: "a", count: 100)).count, PotluckItem.maxNameLength)
    }

    func testPotluckSessions() {
        let session = GroupSession(id: "s", title: "Christmas dinner", joinCode: "K7Q4MZ", createdBy: "host",
                                   createdByName: "Chip", mode: .potluck, options: [],
                                   meetTime: Date().addingTimeInterval(86_400),
                                   hosts: ["sam"], address: "  12 Elm St ", allowsExtras: true)
        XCTAssertTrue(session.isPotluck)
        XCTAssertTrue(session.isHost("host"))
        XCTAssertTrue(session.isHost("sam"))
        XCTAssertFalse(session.isHost("jess"))
        XCTAssertEqual(session.trimmedAddress, "12 Elm St")
        XCTAssertTrue(session.takesExtras)
        XCTAssertFalse(session.canAdd(userID: "jess"))
        XCTAssertNil(session.pickWinner(votes: []))
        XCTAssertEqual(GroupMode.potluck.defaultTitle, "Potluck")
    }

    func testLockedOnceItStarts() {
        let start = Date(timeIntervalSince1970: 1_000_000)
        let session = GroupSession(id: "s", title: "Potluck", joinCode: "K7Q4MZ", createdBy: "host",
                                   createdByName: "Chip", mode: .potluck, options: [], meetTime: start)
        XCTAssertFalse(session.potluckStarted(now: start.addingTimeInterval(-60)))
        XCTAssertTrue(session.potluckStarted(now: start))
        XCTAssertTrue(session.potluckStarted(now: start.addingTimeInterval(3600)))
    }

    func testCurrentNames() {
        let renamed = board.withCurrentNames(["uid-Jess": "Jessica", "host": "Chip M"])
        let mac = renamed.items.first { $0.name == "Mac & cheese" }
        XCTAssertEqual(mac?.claimedBy, "Jessica")
        XCTAssertEqual(mac?.addedBy, "Chip M")
        // Nobody renamed: unchanged.
        XCTAssertEqual(renamed.items.first { $0.name == "Ice" }?.claimedBy, "Sam")
        XCTAssertEqual(renamed.stillNeeded.map(\.name), board.stillNeeded.map(\.name))
    }
}
