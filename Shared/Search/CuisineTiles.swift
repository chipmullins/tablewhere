import Foundation
import CoreLocation
import OSLog
import PickerCore

/// Xcode console: filter on "CuisineTiles".
private let log = Logger(subsystem: "com.chipmullins.forkroad", category: "CuisineTiles")

/// Cuisine labels from Foursquare OS Places (Apache 2.0), served as static
/// tiles at https://tablewhere-cuisine.web.app/fsq/v1/ (refreshed monthly by
/// .github/workflows/cuisine-tiles.yml), or the older copy on the main site.
///
/// Apple says only "Restaurant" for most places. When a search result matches
/// a Foursquare place (`CuisineMatch`), it gets that place's cuisine. Tiles
/// are fetched once per launch, and only where the index says they exist, so
/// outside the covered area this costs one small request and does nothing.
actor CuisineTiles {
    static let shared = CuisineTiles()

    private struct Index: Sendable {
        let labels: [String]
        let tiles: Set<String>
    }

    /// Its own site, refreshed monthly; then the copy on the main site (until that site exists).
    private let bases = [URL(string: "https://tablewhere-cuisine.web.app/fsq/v1/")!,
                         URL(string: "https://\(AppConfig.webHost)/fsq/v1/")!]
    private var base = URL(string: "https://tablewhere-cuisine.web.app/fsq/v1/")!
    private var index: Task<Index?, Never>?
    private var tiles: [String: Task<[FoursquarePlace]?, Never>] = [:]
    private var chainsStarted = false

    /// The Foursquare places within about `radiusMeters` of `center`, or nil if none.
    func near(_ center: CLLocationCoordinate2D, radiusMeters: Double) async -> FoursquareGrid? {
        startChains()
        guard let index = await loadIndex() else { return nil }
        let dLat = radiusMeters / 111_000 + 0.002
        let dLon = dLat / max(0.2, cos(center.latitude * .pi / 180))
        let keys = CuisineMatch.tileKeys(south: center.latitude - dLat, west: center.longitude - dLon,
                                         north: center.latitude + dLat, east: center.longitude + dLon)
        return await grid(keys: keys, index: index, near: center)
    }

    /// Just the tiles under these results (a name search can reach far out).
    func around(_ places: [Place]) async -> FoursquareGrid? {
        startChains()
        guard !places.isEmpty, let index = await loadIndex() else { return nil }
        var keys: [String] = []
        for p in places {
            // A little margin, so a twin just across a tile edge is found.
            for key in CuisineMatch.tileKeys(south: p.latitude - 0.002, west: p.longitude - 0.003,
                                             north: p.latitude + 0.002, east: p.longitude + 0.003)
                where !keys.contains(key) { keys.append(key) }
        }
        return await grid(keys: keys, index: index,
                          near: CLLocationCoordinate2D(latitude: places[0].latitude, longitude: places[0].longitude))
    }

    private func grid(keys all: [String], index: Index, near center: CLLocationCoordinate2D) async -> FoursquareGrid? {
        let keys = all.filter { index.tiles.contains($0) }
        guard !keys.isEmpty else { return nil }
        // All at once: a 10-mile search touches a dozen tiles.
        let places = await withTaskGroup(of: [FoursquarePlace].self) { group in
            for key in keys { group.addTask { await self.tile(key, labels: index.labels) } }
            var all: [FoursquarePlace] = []
            for await batch in group { all += batch }
            return all
        }
        log.info("\(keys.count) tiles, \(places.count) places near \(center.latitude), \(center.longitude)")
        return places.isEmpty ? nil : FoursquareGrid(places)
    }

    private func loadIndex() async -> Index? {
        if index == nil {
            // Always fresh: a "not found" saved from before a deploy would
            // otherwise hide the tiles for up to an hour.
            let bases = bases
            index = Task {
                for candidate in bases {
                    if let found = await Self.fetchIndex(candidate) {
                        self.useBase(candidate)
                        return found
                    }
                }
                return nil
            }
        }
        let result = await index?.value
        if result == nil { index = nil }      // offline: try again next search
        return result
    }

    private func useBase(_ url: URL) { base = url }

    // MARK: Chains ("Local spots only")

    /// Loads the chain list once per launch: the saved copy first (so it
    /// works offline and from the first search), then a fresh one.
    func startChains() {
        guard !chainsStarted else { return }
        chainsStarted = true
        Task { await loadChains() }
    }

    private func loadChains() async {
        if Chains.names.isEmpty, let saved = try? Data(contentsOf: Self.chainsFile), let names = Chains.parse(saved) {
            Chains.names = names
        }
        for candidate in bases {
            let request = URLRequest(url: candidate.appendingPathComponent("chains.json"), cachePolicy: .reloadIgnoringLocalCacheData)
            guard let (data, response) = try? await URLSession.shared.data(for: request),
                  (response as? HTTPURLResponse)?.statusCode == 200,
                  let names = Chains.parse(data), !names.isEmpty else { continue }
            Chains.names = names
            try? data.write(to: Self.chainsFile, options: .atomic)
            log.info("chains: \(names.count) from \(candidate.host ?? "")")
            return
        }
        chainsStarted = false  // offline or not deployed yet: try again next search
    }

    private static var chainsFile: URL {
        FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0].appendingPathComponent("fsq-chains.json")
    }

    private static func fetchIndex(_ base: URL) async -> Index? {
        let request = URLRequest(url: base.appendingPathComponent("index.json"), cachePolicy: .reloadIgnoringLocalCacheData)
        do {
            let (data, response) = try await URLSession.shared.data(for: request)
            let status = (response as? HTTPURLResponse)?.statusCode ?? 0
            if status == 200,
               let json = try JSONSerialization.jsonObject(with: data) as? [String: Any],
               json["v"] as? Int == 1,
               let tiles = json["tiles"] as? [String] {
                log.info("index: \(tiles.count) tiles from \(base.host ?? "")")
                return Index(labels: json["labels"] as? [String] ?? [], tiles: Set(tiles))
            }
            log.error("index: HTTP \(status) from \(base.host ?? "")")
        } catch {
            log.error("index failed (\(base.host ?? "")): \(error.localizedDescription)")
        }
        return nil
    }

    private func tile(_ key: String, labels: [String]) async -> [FoursquarePlace] {
        if tiles[key] == nil {
            let url = base.appendingPathComponent("\(key).json")
            tiles[key] = Task {
                guard let (data, response) = try? await URLSession.shared.data(from: url),
                      (response as? HTTPURLResponse)?.statusCode == 200,
                      let json = try? JSONSerialization.jsonObject(with: data) as? [String: Any],
                      let rows = json["p"] as? [[Any]] else { return nil }
                return rows.compactMap { row -> FoursquarePlace? in
                    guard row.count >= 4, let name = row[0] as? String,
                          let lat = (row[1] as? NSNumber)?.doubleValue,
                          let lon = (row[2] as? NSNumber)?.doubleValue,
                          let code = (row[3] as? NSNumber)?.intValue else { return nil }
                    let flags = row.count > 4 ? (row[4] as? NSNumber)?.intValue ?? 0 : 0
                    let label = code >= 0 && code < labels.count ? labels[code] : nil
                    return FoursquarePlace(name: name, latitude: lat, longitude: lon, label: label, fastFood: flags & 1 != 0)
                }
            }
        }
        guard let places = await tiles[key]?.value else {
            tiles[key] = nil                  // failed: try again next search
            return []
        }
        return places
    }

    /// Relabels results Apple only calls "Restaurant" (or "Fast food"/"Buffet")
    /// with the matching Foursquare place's cuisine.
    nonisolated static func apply(_ places: [Place], grid: FoursquareGrid?) -> [Place] {
        guard let grid else {
            log.info("no tiles for this search: labels unchanged")
            return places
        }
        var changed = 0
        let result = places.map { place in
            let candidates = grid.near(latitude: place.latitude, longitude: place.longitude)
            let match = CuisineMatch.bestMatch(name: place.name, latitude: place.latitude,
                                               longitude: place.longitude, in: candidates)
            guard let label = CuisineMatch.relabel(name: place.name, category: place.category, match: match) else { return place }
            changed += 1
            return place.relabeled(label)
        }
        log.info("relabeled \(changed) of \(places.count) results")
        return result
    }

    /// The task's result if it's ready within `seconds` (the search shouldn't
    /// wait on a slow network for labels). `ready` is false when it ran out of
    /// time, so the caller doesn't keep that unlabeled list.
    nonisolated static func value(of task: Task<FoursquareGrid?, Never>, waitingAtMost seconds: Double) async -> (grid: FoursquareGrid?, ready: Bool) {
        await withCheckedContinuation { (continuation: CheckedContinuation<(grid: FoursquareGrid?, ready: Bool), Never>) in
            let once = ResumeOnce(continuation)
            Task { once.resume((await task.value, true)) }
            Task {
                try? await Task.sleep(nanoseconds: UInt64(seconds * 1_000_000_000))
                once.resume((nil, false))
            }
        }
    }
}

private final class ResumeOnce: @unchecked Sendable {
    private let lock = NSLock()
    private var continuation: CheckedContinuation<(grid: FoursquareGrid?, ready: Bool), Never>?

    init(_ continuation: CheckedContinuation<(grid: FoursquareGrid?, ready: Bool), Never>) { self.continuation = continuation }

    func resume(_ value: (grid: FoursquareGrid?, ready: Bool)) {
        lock.lock()
        let c = continuation
        continuation = nil
        lock.unlock()
        c?.resume(returning: value)
    }
}
