import SwiftUI
import CoreLocation
import PickerCore

/// What a row in the group place picker shows on the right.
enum PlacePickerAccessory {
    /// Multi-select (starting a vote): a checkmark circle.
    case check(isOn: Bool)
    /// Add one at a time (suggesting a place): a plus, or a spinner while it's added.
    case add(isBusy: Bool)
}

/// Where a place picker looks when you're not searching by name.
enum PickerSource: String, CaseIterable, Identifiable {
    case nearby, favorites, interested
    var id: Self { self }
    var title: String {
        switch self {
        case .nearby: return "Nearby"
        case .favorites: return "Favorites"
        case .interested: return "To try"
        }
    }
}

/// The filters a group picker searches with. Starts from Discover's, but
/// changing them here doesn't change Discover.
/// The organizer's "Keep picks within": the picker searches only that far
/// from the group area, and places past it can't be picked.
struct PickerDistanceLimit: Equatable {
    let area: GroupArea
    let miles: Int

    init?(session: GroupSession, userID: String?) {
        guard let userID, session.limitsDistance(for: userID),
              let area = session.area, let miles = session.groupFilters?.maxMiles else { return nil }
        self.area = area
        self.miles = miles
    }

    init(area: GroupArea, miles: Int) {
        self.area = area
        self.miles = miles
    }
}

struct PlacePickerFilters: Equatable {
    var cuisines: Set<CuisineFilter> = []
    var diet: DietFilter = .none
    var radiusMiles: Double = 2

    init(cuisines: Set<CuisineFilter> = [], diet: DietFilter = .none, radiusMiles: Double = 2) {
        self.cuisines = cuisines
        self.diet = diet
        self.radiusMiles = radiusMiles
    }

    init(_ area: SearchArea) {
        self.init(cuisines: area.cuisines, diet: area.diet, radiusMiles: area.radiusMiles)
    }
}

/// Picking places for a group vote, with the same filters as Discover:
/// radius, cuisines (up to 4), diet, no fast food, plus a name search.
///
/// Its body is list sections, so put it inside a `List` or `Form`, and pass
/// the text from the list's `.searchable` field as `query`. Used by the app
/// (new group, suggest a place) and the iMessage extension.
struct GroupPlacePicker: View {
    let query: String
    /// Where to search. Nil means no live search (only `startingNearby` is
    /// shown) until you pick an area.
    let center: CLLocationCoordinate2D?
    /// What `center` is called ("Near you", "Lexington, KY"), shown on the
    /// "Searching near" row.
    var centerName: String = "Your search area"
    let favorites: [Place]
    let interested: [Place]
    /// Filters to start with, and results that already match them (skips a search).
    let startingFilters: PlacePickerFilters
    let startingNearby: [Place]
    /// Blacklist and "No fast food".
    let rules: Randomizer.Rules
    /// Places already in the vote; hidden.
    var excludedIDs: Set<String> = []
    /// The group's scrambled blacklists (and its session ID to scramble with):
    /// places anyone in the group blacklisted are hidden.
    var groupBlockedHashes: Set<String> = []
    var sessionID: String?
    /// The organizer's group filters (No fast food / No coffee & sweets):
    /// places that break them are hidden, and a name search shows them greyed.
    var groupFilters: GroupFilters? = nil
    /// The organizer's distance limit, when it applies to you.
    var distanceLimit: PickerDistanceLimit? = nil
    var search: PlaceSearching = MapKitPlaceSearch()
    let accessory: (Place) -> PlacePickerAccessory
    var isDisabled: (Place) -> Bool = { _ in false }
    /// Told when you pick a different area (nil: back to `center`).
    var onAreaChange: (PickerArea?) -> Void = { _ in }
    /// Set: tapping a row's name opens the restaurant (the check or plus
    /// still picks it). Nil: the whole row picks it, as in iMessage.
    var onShowDetail: ((Place) -> Void)? = nil
    let onTap: (Place) -> Void

    @State private var filters: PlacePickerFilters?
    /// Nearby, Favorites, or To try. Remembered between pickers.
    @AppStorage("placePickerSource") private var source: PickerSource = .nearby
    @State private var nearby: [Place] = []
    @State private var isLoadingNearby = false
    @State private var nearbyError: String?
    @State private var results: [Place] = []
    @State private var isSearching = false
    @State private var searchedQuery: String?
    /// The filters and spot `nearby` was loaded with (so clearing a search doesn't search again).
    @State private var loadedKey: NearbyKey?
    /// A spot picked for this picker only (Discover and Spin keep theirs).
    @State private var pickedArea: PickerArea?
    @State private var showAreaSheet = false
    @State private var showAreaMap = false
    @State private var showWhereSheet = false

    /// What a nearby search depends on.
    private struct NearbyKey: Equatable {
        var filters: PlacePickerFilters
        var area: PickerArea?
    }
    private var nearbyKey: NearbyKey { NearbyKey(filters: current, area: pickedArea) }

    private var trimmedQuery: String { query.trimmingCharacters(in: .whitespaces) }
    private var isTextSearch: Bool { trimmedQuery.count >= 2 }
    private var current: PlacePickerFilters { filters ?? startingFilters }
    /// The group area when there's a distance limit, else the picked spot, else the usual center.
    private var searchCenter: CLLocationCoordinate2D? {
        if let distanceLimit {
            return CLLocationCoordinate2D(latitude: distanceLimit.area.latitude, longitude: distanceLimit.area.longitude)
        }
        return pickedArea?.coordinate ?? center
    }
    /// How far to look: the slider, or the organizer's limit if it's set.
    private var radiusMiles: Double {
        distanceLimit.map { Double($0.miles) } ?? current.radiusMiles
    }

    private var filtersBinding: Binding<PlacePickerFilters> {
        Binding(get: { current }, set: { filters = $0 })
    }

    /// `chosen`: your saved lists or a name search, where a coffee shop is
    /// there on purpose (No coffee & sweets only trims nearby results).
    /// `keepsFiltered`: a name search, where places the group filters don't
    /// allow stay in the list (greyed) so you know why yours isn't there.
    private func available(_ places: [Place], chosen: Bool = false, keepsFiltered: Bool = false) -> [Place] {
        var rules = self.rules
        if chosen { rules.excludeCoffeeAndSweets = false; rules.includeBars = true }
        // The organizer's "Show bars" shows them in everyone's picker.
        if groupFilters?.allowBars == true { rules.includeBars = true }
        return Randomizer.eligible(places, rules: rules).filter { place in
            if excludedIDs.contains(place.id) { return false }
            if !keepsFiltered && filterRule(place) != nil { return false }
            if let sessionID, !groupBlockedHashes.isEmpty,
               groupBlockedHashes.contains(GroupBlacklist.hash(placeID: place.id, sessionID: sessionID)) { return false }
            return true
        }
    }

    /// Why the group's filters don't allow this place ("no fast food",
    /// "over 5 mi away"), or nil.
    private func filterRule(_ place: Place) -> String? {
        if let rule = groupFilters?.rule(name: place.name, category: place.category) { return rule }
        guard let distanceLimit else { return nil }
        return GroupFilters(maxMiles: distanceLimit.miles)
            .distanceRule(latitude: place.latitude, longitude: place.longitude, area: distanceLimit.area)
    }

    var body: some View {
        if isTextSearch {
            // Searching: results first (the filters don't apply to a name
            // search, so they step aside until the search is cleared).
            Section {
                if isSearching && results.isEmpty {
                    skeletonRows
                } else if !isSearching && searchedQuery == trimmedQuery && available(results, chosen: true, keepsFiltered: true).isEmpty {
                    statusRow("No restaurants found for “\(trimmedQuery)”. Try a broader word like “pizza.”")
                }
                ForEach(available(results, chosen: true, keepsFiltered: true)) { place in
                    pickRow(place, disabled: isDisabled(place) || filterRule(place) != nil)
                }
            } header: {
                Text("Results")
            }
            .listRowBackground(Theme.surface)
            .task(id: TextSearchKey(query: trimmedQuery, area: pickedArea)) { await runTextSearch() }
        } else {
            // Pick where to look: nearby (with filters), or one of your lists.
            Section {
                Picker("Show", selection: $source) {
                    ForEach(PickerSource.allCases) { Text($0.title).tag($0) }
                }
                .pickerStyle(.segmented)
                .sensoryFeedback(Haptic.tick, trigger: source)
            }
            .listRowBackground(Color.clear)
            .listRowInsets(EdgeInsets(top: 4, leading: 0, bottom: 4, trailing: 0))

            switch source {
            case .nearby:
                nearbySections
            case .favorites:
                let favs = available(favorites, chosen: true)
                section("Your favorites", favs)
                if favs.isEmpty {
                    statusRow(favorites.isEmpty
                              ? "Tap the heart on a restaurant to see it here."
                              : "None of your favorites can be added here.")
                }
            case .interested:
                let wants = available(interested, chosen: true)
                section("To try", wants)
                if wants.isEmpty {
                    statusRow(interested.isEmpty
                              ? "Curious about a place? Bookmark it and it shows up here."
                              : "None of your places to try can be added here.")
                }
            }
        }
    }

    /// Nearby: where to look, the filters, then the results.
    @ViewBuilder
    private var nearbySections: some View {
        Section {
            areaRow
                .listRowInsets(EdgeInsets(top: 4, leading: 0, bottom: 4, trailing: 0))
                .listRowBackground(Color.clear)
                // On one row, not the Section (a List can repeat Section modifiers per row).
                .task(id: nearbyKey) { await loadNearby() }
                .onChange(of: pickedArea) { onAreaChange(pickedArea) }
            // One row of chips: Filters (diet, leave out, bars), then cuisines.
            CuisineChips(selection: filtersBinding.cuisines, diet: filtersBinding.diet, dietInFilters: true)
                .listRowInsets(EdgeInsets(top: 4, leading: 16, bottom: 8, trailing: 16))
                .listRowBackground(Color.clear)
        } footer: {
            let notes = [groupFilters?.summary.map { "\($0), so those places are hidden." },
                         groupBlockedHashes.isEmpty ? nil : "Places anyone in the group has blacklisted are hidden."]
                .compactMap { $0 }
            if !notes.isEmpty { Text(notes.joined(separator: " ")) }
        }

        let near = available(nearby)
        section(nearbyTitle, near)
        if isLoadingNearby && near.isEmpty {
            Section(nearbyTitle) { skeletonRows }
                .listRowBackground(Theme.surface)
        } else if let nearbyError {
            statusRow(nearbyError)
        } else if near.isEmpty {
            statusRow(searchCenter == nil
                      ? "Choose where to look above, or search by name."
                      : "Nothing matches. Try a bigger radius, fewer filters, or search above.")
        }
    }

    /// "Nearby within 4 mi", "Vegan Thai within 4 mi of Lexington": the diet
    /// lives in the Filters sheet, so the title says when one is on.
    private var nearbyTitle: String {
        let radius = RadiusSlider.label(radiusMiles)
        let diet = current.diet == .none ? nil : current.diet.label
        let cuisines = current.cuisines.isEmpty ? nil : CuisineFilter.summary(of: current.cuisines)
        let what = [diet, cuisines].compactMap { $0 }.joined(separator: " ")
        if let pickedArea {
            return "\(what.isEmpty ? "Places" : what) within \(radius) of \(pickedArea.name)"
        }
        return "\(what.isEmpty ? "Nearby" : what) within \(radius)"
    }

    /// "Searching near …" (opens the area sheet), with quick chips for the
    /// map and for going back to the usual area.
    @ViewBuilder
    private var areaRow: some View {
        if let distanceLimit {
            // Set by the organizer: nothing to change here.
            HStack(spacing: 10) {
                Image(systemName: "scope").foregroundStyle(Theme.accentText)
                VStack(alignment: .leading, spacing: 2) {
                    Text("The organizer kept picks within").font(Theme.body(12)).foregroundStyle(Theme.muted)
                    Text("\(distanceLimit.miles) mi of \(distanceLimit.area.name)")
                        .font(Theme.body(16, .semibold))
                        .foregroundStyle(Theme.text)
                        .lineLimit(1)
                }
                Spacer()
            }
            .padding(.horizontal, 14)
            .frame(minHeight: 56)
            .background(Theme.surface, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
            .accessibilityElement(children: .combine)
        } else {
            areaPicker
        }
    }

    /// One row: where it's looking and how far ("Lexington, KY · within 4 mi").
    /// It opens Where to look (another area, the map, back to the usual
    /// area, how far), so all of those stay one tap away.
    private var areaPicker: some View {
        Button { showWhereSheet = true } label: {
            HStack(spacing: 10) {
                Image(systemName: pickedArea == nil ? "location.fill" : "mappin")
                    .foregroundStyle(Theme.accentText)
                (Text(pickedArea?.name ?? (searchCenter == nil ? "Choose where to look" : centerName))
                    .font(Theme.body(16, .semibold))
                    .foregroundStyle(Theme.text)
                 + Text(searchCenter == nil ? "" : " · within \(RadiusSlider.label(current.radiusMiles))")
                    .font(Theme.body(15))
                    .foregroundStyle(Theme.muted))
                    .lineLimit(1)
                Spacer(minLength: 4)
                Image(systemName: "chevron.right").font(Theme.body(12, .bold)).foregroundStyle(Theme.muted)
            }
            .padding(.horizontal, 14)
            .frame(minHeight: 52)
            .background(Theme.surface, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
            .contentShape(Rectangle())
        }
        .buttonStyle(.pressable)
        .accessibilityLabel("Where to look: \(pickedArea?.name ?? centerName), within \(RadiusSlider.label(current.radiusMiles))")
        .accessibilityHint("Change the area or how far to look")
        .sheet(isPresented: $showWhereSheet) { whereSheet }
    }

    /// Where to look: the area (search, map, back to the usual one) and how far.
    private var whereSheet: some View {
        NavigationStack {
            List {
                Section {
                    HStack(spacing: 10) {
                        Image(systemName: pickedArea == nil ? "location.fill" : "mappin").foregroundStyle(Theme.accentText)
                        Text(pickedArea?.name ?? (searchCenter == nil ? "No area yet" : centerName))
                            .font(Theme.body(16, .semibold))
                            .foregroundStyle(Theme.text)
                        Spacer()
                    }
                    Button { showAreaSheet = true } label: {
                        Label("Search another city or neighborhood", systemImage: "magnifyingglass")
                    }
                    Button { showAreaMap = true } label: {
                        Label("Choose on map", systemImage: "map")
                    }
                    if pickedArea != nil && center != nil {
                        Button { pickedArea = nil } label: {
                            Label("Back to \(centerName)", systemImage: "arrow.uturn.backward")
                        }
                    }
                } header: {
                    Text("Area")
                }
                .listRowBackground(Theme.surface)
                Section {
                    RadiusSlider(miles: filtersBinding.radiusMiles)
                        .listRowInsets(EdgeInsets(top: 4, leading: 0, bottom: 4, trailing: 0))
                        .listRowBackground(Color.clear)
                } header: {
                    Text("How far")
                }
            }
            .tint(Theme.accentText)
            .scrollContentBackground(.hidden)
            .background(Theme.night)
            .navigationTitle("Where to look")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) { Button("Done") { showWhereSheet = false }.bold() }
            }
            .sheet(isPresented: $showAreaSheet) {
                PickerAreaSheet(defaultCenter: center, defaultName: centerName,
                                current: pickedArea) { pickedArea = $0 }
            }
            .fullScreenCover(isPresented: $showAreaMap) {
                PickerMapView(start: searchCenter, radiusMiles: current.radiusMiles) { pickedArea = $0 }
            }
        }
        .presentationDetents([.medium, .large])
        .presentationBackground(Theme.night)
    }

    @ViewBuilder
    private func section(_ title: String, _ places: [Place]) -> some View {
        if !places.isEmpty {
            Section(title) {
                ForEach(places) { place in
                    pickRow(place, disabled: isDisabled(place))
                }
            }
            .listRowBackground(Theme.surface)
        }
    }

    /// One place: the whole row picks it, or (with `onShowDetail`) its name
    /// opens the restaurant and the check or plus picks it.
    @ViewBuilder
    private func pickRow(_ place: Place, disabled: Bool) -> some View {
        if let onShowDetail {
            HStack(spacing: 8) {
                Button { onShowDetail(place) } label: { placeLabel(place) }
                    .buttonStyle(.borderless)
                    .accessibilityHint("Opens the restaurant")
                if filterRule(place) == nil {
                    Button { onTap(place) } label: {
                        accessoryIcon(place).frame(width: 44, height: 44)
                    }
                    .buttonStyle(.borderless)
                    .disabled(disabled)
                    .accessibilityLabel(pickLabel(place))
                }
            }
            .sensoryFeedback(Haptic.tick, trigger: isSelected(place))
            .sensoryFeedback(trigger: isAdding(accessory(place))) { old, new in !old && new ? Haptic.commit : nil }
        } else {
            Button { onTap(place) } label: { row(place) }
                .disabled(disabled)
        }
    }

    /// The icon, name and category part of a row.
    private func placeLabel(_ place: Place) -> some View {
        let rule = filterRule(place)
        return HStack(spacing: 12) {
            MonogramTile(name: place.name, category: place.category, size: 36)
            VStack(alignment: .leading, spacing: 2) {
                Text(place.name).foregroundStyle(Theme.text)
                Text(rule.map { "Not allowed in this group (\($0))" } ?? "\(place.category) · \(place.distanceLabel)")
                    .font(Theme.body(12))
                    .foregroundStyle(Theme.muted)
            }
            Spacer(minLength: 0)
        }
        .opacity(rule == nil ? 1 : 0.5)
        .contentShape(Rectangle())
        .accessibilityElement(children: .combine)
    }

    @ViewBuilder
    private func accessoryIcon(_ place: Place) -> some View {
        switch accessory(place) {
        case .check(let isOn):
            Image(systemName: isOn ? "checkmark.circle.fill" : "circle")
                .font(Theme.body(22))
                .foregroundStyle(isOn ? Theme.accentText : Theme.muted.opacity(0.5))
        case .add(let isBusy):
            if isBusy { ProgressView() }
            else { Image(systemName: "plus.circle.fill").font(Theme.body(22)).foregroundStyle(Theme.accentText) }
        }
    }

    private func pickLabel(_ place: Place) -> String {
        switch accessory(place) {
        case .check(let isOn): return isOn ? "Remove \(place.name)" : "Choose \(place.name)"
        case .add: return "Add \(place.name)"
        }
    }

    private func row(_ place: Place) -> some View {
        let kind = accessory(place)
        let rule = filterRule(place)
        return HStack(spacing: 12) {
            MonogramTile(name: place.name, category: place.category, size: 36)
            VStack(alignment: .leading, spacing: 2) {
                Text(place.name).foregroundStyle(Theme.text)
                Text(rule.map { "Not allowed in this group (\($0))" } ?? "\(place.category) · \(place.distanceLabel)")
                    .font(Theme.body(12))
                    .foregroundStyle(Theme.muted)
            }
            Spacer()
            // Not allowed in this group: no check or plus to tap.
            if rule == nil {
                switch kind {
                case .check(let isOn):
                    Image(systemName: isOn ? "checkmark.circle.fill" : "circle")
                        .font(Theme.body(22))
                        .foregroundStyle(isOn ? Theme.accentText : Theme.muted.opacity(0.5))
                        .accessibilityHidden(true)
                case .add(let isBusy):
                    if isBusy { ProgressView() }
                    else { Image(systemName: "plus.circle.fill").foregroundStyle(Theme.accentText) }
                }
            }
        }
        .opacity(rule == nil ? 1 : 0.5)
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(isSelected(place) ? .isSelected : [])
        // Per row, from its own state, so only the tapped row plays: a tick
        // when it's checked or unchecked, a commit when it starts being added.
        .sensoryFeedback(Haptic.tick, trigger: isSelected(place))
        .sensoryFeedback(trigger: isAdding(kind)) { old, new in !old && new ? Haptic.commit : nil }
    }

    private func isAdding(_ accessory: PlacePickerAccessory) -> Bool {
        if case .add(isBusy: true) = accessory { return true }
        return false
    }

    private func isSelected(_ place: Place) -> Bool {
        if case .check(isOn: true) = accessory(place) { return true }
        return false
    }

    private func statusRow(_ text: String) -> some View {
        Text(text).font(Theme.body(14)).foregroundStyle(Theme.muted)
            .listRowBackground(Color.clear)
    }

    /// Three placeholder rows while results load (VoiceOver hears one "Loading").
    private var skeletonRows: some View {
        ForEach(0..<3, id: \.self) { index in
            ListRowPlaceholder()
                .loadingSkeleton(announces: index == 0)
        }
    }

    // MARK: Searching

    private struct TextSearchKey: Equatable {
        var query: String
        var area: PickerArea?
    }

    private func loadNearby() async {
        let key = nearbyKey
        let wanted = key.filters
        if loadedKey == key && !nearby.isEmpty { return }
        // Moved somewhere else: don't leave the old area's places up while searching.
        if loadedKey?.area != key.area {
            nearby = []
            isLoadingNearby = true  // skeletons, not "Nothing matches", while it waits
        }
        // Discover already searched with these filters, in the same place: reuse its results.
        if key.area == nil && distanceLimit == nil && wanted == startingFilters && !startingNearby.isEmpty {
            nearby = startingNearby
            nearbyError = nil
            loadedKey = key
            isLoadingNearby = false
            return
        }
        guard let center = searchCenter else {
            nearby = startingNearby.filter {
                CuisineFilter.matches(wanted.cuisines, name: $0.name, category: $0.category)
                    && $0.distanceMeters <= radiusMiles * Place.metersPerMile
            }
            loadedKey = key
            isLoadingNearby = false
            return
        }
        // Wait until the slider or chips settle (MapKit limits searches per minute).
        try? await Task.sleep(for: .milliseconds(450))
        guard !Task.isCancelled else { return }
        isLoadingNearby = true
        nearbyError = nil
        defer { isLoadingNearby = false }
        do {
            let found = try await search.search(near: center,
                                                radiusMeters: radiusMiles * Place.metersPerMile,
                                                cuisines: wanted.cuisines,
                                                diet: wanted.diet)
            guard !Task.isCancelled else { return }
            nearby = found
            loadedKey = key
        } catch is CancellationError {
        } catch {
            guard !Task.isCancelled else { return }
            nearbyError = "Couldn’t load nearby places. Check your connection."
        }
    }

    private func runTextSearch() async {
        let text = trimmedQuery
        guard text.count >= 2, let center = searchCenter else {
            results = []
            searchedQuery = nil
            return
        }
        try? await Task.sleep(for: .milliseconds(350))
        guard !Task.isCancelled else { return }
        isSearching = true
        defer { isSearching = false }
        // A name search looks at least 15 miles out, like Discover's (or
        // just past the organizer's limit, so a place over it shows greyed).
        let radius = (distanceLimit.map { Double($0.miles) + 2 } ?? max(current.radiusMiles, 15)) * Place.metersPerMile
        if let found = try? await search.search(text: text, near: center, radiusMeters: radius),
           !Task.isCancelled {
            results = found
            searchedQuery = text
        }
    }
}
