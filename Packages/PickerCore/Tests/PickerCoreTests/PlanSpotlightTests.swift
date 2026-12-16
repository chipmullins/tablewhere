import XCTest
@testable import PickerCore

final class PlanSpotlightTests: XCTestCase {
    let now = Date(timeIntervalSince1970: 1_800_000_000)
    let place = Place(id: "p", name: "Bella Notte", category: "Italian", latitude: 38, longitude: -84.5, distanceMeters: 0)

    func session(_ id: String, mode: GroupMode, created: TimeInterval = -3600, meet: TimeInterval? = nil,
                 status: GroupStatus = .open, winner: Bool = false) -> GroupSession {
        let option = GroupOption(place: place, addedBy: "Chip", addedByID: "me")
        return GroupSession(id: id, title: id, joinCode: "ABC123", createdBy: "me", createdByName: "Chip",
                            createdAt: now.addingTimeInterval(created), mode: mode, status: status,
                            options: [option], winnerID: winner ? option.id : nil,
                            meetTime: meet.map { now.addingTimeInterval($0) })
    }

    func testRelevance() {
        XCTAssertTrue(PlanSpotlight.isRelevant(session("vote", mode: .vote), now: now), "open vote")
        XCTAssertFalse(PlanSpotlight.isRelevant(session("old", mode: .vote, created: -4 * 86400), now: now), "stale vote")
        XCTAssertTrue(PlanSpotlight.isRelevant(session("tmrw", mode: .plan, meet: 86400, winner: true), now: now))
        XCTAssertFalse(PlanSpotlight.isRelevant(session("week", mode: .plan, meet: 5 * 86400, winner: true), now: now), "too far off")
        XCTAssertTrue(PlanSpotlight.isRelevant(session("now", mode: .plan, meet: -3600, winner: true), now: now), "started an hour ago")
        XCTAssertFalse(PlanSpotlight.isRelevant(session("past", mode: .plan, meet: -3 * 3600, winner: true), now: now), "over")
        XCTAssertFalse(PlanSpotlight.isRelevant(session("decided", mode: .vote, status: .decided, winner: true), now: now),
                       "decided with no time: nothing to do")
        XCTAssertTrue(PlanSpotlight.isRelevant(session("potluck", mode: .potluck, meet: 30 * 3600), now: now))
    }

    func testPickSoonest() {
        let picked = PlanSpotlight.pick([
            session("vote", mode: .vote),
            session("tonight", mode: .plan, meet: 4 * 3600, winner: true),
            session("tomorrow", mode: .potluck, meet: 30 * 3600),
            session("week", mode: .plan, meet: 6 * 86400, winner: true),
        ], now: now)
        XCTAssertEqual(picked?.session.id, "tonight")
        XCTAssertEqual(picked?.others, 2)
        XCTAssertNil(PlanSpotlight.pick([session("old", mode: .vote, created: -5 * 86400)], now: now))
    }

    func testAction() {
        XCTAssertEqual(PlanSpotlight.action(for: session("v", mode: .vote), userID: "you", hasVoted: false), .vote)
        XCTAssertEqual(PlanSpotlight.action(for: session("v", mode: .vote), userID: "you", hasVoted: true), .open)
        XCTAssertEqual(PlanSpotlight.action(for: session("s", mode: .spin), userID: "you", hasVoted: false), .addPick)
        XCTAssertEqual(PlanSpotlight.action(for: session("s", mode: .spin), userID: "me", hasVoted: false), .open, "already picked")
        XCTAssertEqual(PlanSpotlight.action(for: session("d", mode: .plan, meet: 3600, winner: true), userID: "you", hasVoted: false), .directions)
        XCTAssertEqual(PlanSpotlight.action(for: session("p", mode: .potluck, meet: 3600), userID: "you", hasVoted: false), .open)
    }
}
