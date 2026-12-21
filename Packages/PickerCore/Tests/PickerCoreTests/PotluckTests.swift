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

    // MARK: Categories (1.4)

    private func spot(_ name: String, of category: String, by person: String, _ minute: Double, tbd: Bool = false) -> PotluckItem {
        PotluckItem(id: "\(category)-\(person)", name: name, addedBy: person, addedByID: "uid-\(person)",
                    claimedBy: person, claimedByID: "uid-\(person)", createdAt: Date(timeIntervalSince1970: minute * 60),
                    spotOf: category, tbd: tbd ? true : nil)
    }

    private var categories: PotluckBoard {
        PotluckBoard([
            item("Turkey", 1, claimedBy: "Chip"),
            PotluckItem(id: "Desserts", name: "Desserts", addedBy: "Chip", addedByID: "host",
                        createdAt: Date(timeIntervalSince1970: 120), spots: 3),
            PotluckItem(id: "Sides", name: "Sides", addedBy: "Chip", addedByID: "host",
                        createdAt: Date(timeIntervalSince1970: 180), spots: 2),
            spot("Brownies", of: "Desserts", by: "Sam", 5),
            spot("Desserts", of: "Desserts", by: "Jo", 6, tbd: true),
            spot("Green beans", of: "Sides", by: "Ana", 7),
            spot("Rolls", of: "Sides", by: "Rob", 8),
            spot("Corn", of: "Sides", by: "Lee", 9),   // two at once: "3 of 2"
        ])
    }

    func testCategoriesStayNeededUntilFull() {
        let board = categories
        XCTAssertEqual(board.stillNeeded.map(\.name), ["Desserts"], "Sides is full (even over)")
        XCTAssertEqual(board.openSpots(in: board.items.first { $0.id == "Desserts" }!), 1)
        XCTAssertEqual(board.openSpots(in: board.items.first { $0.id == "Sides" }!), 0, "never below 0")
        XCTAssertEqual(board.spots(in: board.items.first { $0.id == "Sides" }!).map(\.name), ["Green beans", "Rolls", "Corn"])
    }

    func testCategoriesCountEachSpot() {
        let board = categories
        // Turkey 1 + Desserts 3 + Sides 2 = 6 places; 1 + 2 + 2 (capped) = 5 taken.
        XCTAssertEqual(board.totalCount, 6)
        XCTAssertEqual(board.claimedCount, 5)
        XCTAssertEqual(board.progressLine, "5 of 6 claimed")
        XCTAssertEqual(board.neededLine, "1 still needed")
        XCTAssertEqual(board.listed.map(\.name), ["Turkey", "Desserts", "Sides"])
    }

    func testSpotsShowWhatTheyBring() {
        let board = categories
        XCTAssertEqual(board.bringing.map { board.label(for: $0) },
                       ["Turkey", "Brownies", "Desserts, TBD", "Green beans", "Rolls", "Corn"])
        XCTAssertEqual(board.mine("uid-Jo").map(\.id), ["Desserts-Jo"])
        XCTAssertNil(board.duplicate(of: "Brownies"), "spots aren't the list")
        XCTAssertNotNil(board.duplicate(of: "desserts"))
    }

    func testRemovedCategoryDropsItsSpots() {
        var items = categories.items
        items.removeAll { $0.id == "Desserts" }
        let board = PotluckBoard(items)
        XCTAssertFalse(board.bringing.contains { $0.spotOf == "Desserts" })
        XCTAssertEqual(board.totalCount, 3)
    }

    // 1.4: suggestions, the general-item prompt, and your spot number.

    func testSuggestionsWaitForAnOrganizer() {
        let ice = PotluckItem(id: "Ice", name: "Ice", addedBy: "Sam", addedByID: "uid-Sam",
                              status: .suggested, createdAt: Date(timeIntervalSince1970: 120))
        let board = PotluckBoard([item("Turkey", 1), ice, item("Rolls", 3, status: .notNeeded)])
        XCTAssertEqual(board.suggested.map(\.name), ["Ice"])
        XCTAssertEqual(board.notNeeded.map(\.name), ["Rolls"])
        XCTAssertFalse(board.stillNeeded.contains { $0.id == "Ice" })
        XCTAssertEqual(board.totalCount, 1)
        let added = PotluckBoard(board.items.map { item in
            var item = item
            if item.id == "Ice" { item.status = .needed }
            return item
        })
        XCTAssertEqual(added.stillNeeded.map(\.name), ["Turkey", "Ice"])
        XCTAssertEqual(added.suggester(of: added.items.first { $0.id == "Ice" }!, organizers: ["host"]), "Sam")
        XCTAssertNil(added.suggester(of: added.items.first { $0.id == "Turkey" }!, organizers: ["host"]))
    }

    func testGeneralItemAsksWhichOne() {
        XCTAssertEqual(PotluckBoard.singular("Desserts"), "dessert")
        XCTAssertEqual(PotluckBoard.singular(" Sides "), "side")
        XCTAssertEqual(PotluckBoard.singular("Berries"), "berry")
        XCTAssertNil(PotluckBoard.singular("Glass"))
        XCTAssertNil(PotluckBoard.singular("Paper goods"))
        XCTAssertEqual(PotluckBoard.claimPrompt("Sides"), "That’s a general item. Which side are you bringing?")
        XCTAssertEqual(PotluckBoard.claimPrompt("Paper goods"), "That’s a general item. What are you bringing for Paper goods?")
    }

    func testSpotPositionCountsFromOne() {
        let board = categories
        let jo = board.items.first { $0.id == "Desserts-Jo" }!
        XCTAssertEqual(board.spotPosition(jo)?.index, 2)
        XCTAssertEqual(board.spotPosition(jo)?.total, 3)
        XCTAssertNil(board.spotPosition(board.items.first { $0.id == "Turkey" }!))
    }
}
