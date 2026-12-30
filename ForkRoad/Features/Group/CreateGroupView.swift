import SwiftUI
import SwiftData
import PickerCore
import CoreLocation

/// Sheet for starting a group plan: how you'll decide, a name, then the
/// places (chosen in their own sheet, or drawn from nearby for Surprise us).
struct CreateGroupView: View {
    /// A place picked already (Spin → "Make it a group plan"): starts as "I'll pick" with it.
    var startingPlace: Place? = nil
    var onCreated: (GroupSession) -> Void

    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @Query(sort: \SavedPlace.savedAt, order: .reverse) private var saved: [SavedPlace]
    @Query private var blockedPlaces: [BlockedPlace]
    @Query private var blockedCategories: [BlockedCategory]

    @State private var title = ""
    @State private var setup: SetupMode = .vote
    @State private var closesIn: Int? = nil
    @State private var selected: [Place] = []
    @State private var showPicker = false
    @State private var isCreating = false
    @State private var errorMessage: String?
    /// An area picked in the place picker (or Surprise us); saved on the plan for everyone.
    @State private var pickedArea: PickerArea?
    @State private var startTaps = 0
    // Surprise us (its own area, so switching modes doesn't mix them up)
    @State private var surpriseArea: PickerArea?
    @State private var surpriseFilters: PlacePickerFilters?
    @State private var wheel: [Place] = []
    @State private var isLoadingWheel = true
    /// Vote, spin, and Surprise us: "Set a date & time" (I'll pick always has one).
    @State private var hasTime = false
    /// Vote and Spin our picks: No fast food / Local spots only / No coffee & sweets for everyone (off by default).
    @State private var groupFilters = GroupFilters()
    private var usesGroupFilters: Bool { setup == .vote || setup == .spin }
    /// Your own places that the filters you turned on don't allow.
    private var picksBreakingFilters: [Place] {
        guard usesGroupFilters else { return [] }
        // The distance limit covers a spin's every pick; a vote's organizer sets the list.
        let area = setup == .spin ? groupArea(creatorName: "") : nil
        return selected.filter {
            !groupFilters.allows($0)
                || groupFilters.distanceRule(latitude: $0.latitude, longitude: $0.longitude, area: area) != nil
        }
    }
    // "I'll pick" (and the optional time for the others)
    @State private var meetTime = PlanSetupRows.defaultMeetTime()
    @State private var note = ""
    @State private var asksRSVP = false
    @State private var hasReplyBy = false
    @State private var replyBy = PlanSetupRows.defaultReplyBy(for: PlanSetupRows.defaultMeetTime())
    /// An "I'll pick" plan that was just made: the share sheet opens with it
    /// (the button said "Send the plan"), then you land on the plan.
    @State private var createdPlan: GroupSession?
    /// The same plan, kept until the share sheet has closed.
    @State private var sessionBeingShared: GroupSession?
    // Potluck (its own kind of plan, not a way to pick a restaurant)
    @State private var isPotluck = false
    /// Until you pick how to decide, the choices are a full list; after,
    /// they shrink to chips at the top so the rest fits on screen.
    @State private var modeChosen = false
    @State private var potluckItems: [PotluckDraft] = []
    @State private var newPotluckItem = ""
    @State private var address = ""
    @State private var allowsExtras = true
    // Order together: one place (picked like "I'll pick"), an order-by time,
    // pickup or delivery, and where friends pay you back (remembered).
    @State private var isOrder = false
    @State private var hasOrderBy = true
    @State private var orderBy = Date().addingTimeInterval(45 * 60)
    @State private var pickupKind: PickupKind = .pickup
    /// Nobody pays anyone back (the company's covering it).
    @State private var orderCovered = false
    @AppStorage("orderVenmo") private var venmoHandle = ""
    @AppStorage("orderCashApp") private var cashAppHandle = ""

    static let maxVoteOptions = GroupMode.maxStartingVoteOptions
    /// In a spin everyone adds one place, starting with you; a plan has one.
    private var maxOptions: Int { setup == .vote ? Self.maxVoteOptions : 1 }
    private var isSingle: Bool { setup != .vote }

    private var rules: Randomizer.Rules {
        model.rules(blockedPlaces: blockedPlaces, blockedCategories: blockedCategories)
    }
    private func savedPlaces(in list: SavedList) -> [Place] {
        saved.filter { $0.list == list && $0.isShareable }.map { $0.asPlace(from: model.center) }
    }

    var body: some View {
        NavigationStack {
            Form {
                if modeChosen {
                    modeChips
                } else {
                    modeSection
                }
                if modeChosen { nameSection }

                if !modeChosen {
                    EmptyView()
                } else if isPotluck {
                    potluckSections
                } else if isOrder {
                    placesSection
                    orderSections
                } else {
                    switch setup {
                    case .surprise:
                        SurpriseWheelSection(
                            center: model.hasLocation ? model.center : nil,
                            centerName: model.locationName,
                            startingFilters: PlacePickerFilters(model.searchArea),
                            startingNearby: model.places,
                            rules: rules,
                            search: model.placeSearch,
                            area: $surpriseArea,
                            filters: Binding(get: { surpriseFilters ?? PlacePickerFilters(model.searchArea) },
                                             set: { surpriseFilters = $0 }),
                            wheel: $wheel,
                            isLoading: $isLoadingWheel
                        )
                    case .vote, .spin, .plan:
                        placesSection
                        if usesGroupFilters { groupFiltersSection }
                        if setup == .plan {
                            PlanSetupRows(meetTime: $meetTime, note: $note, asksRSVP: $asksRSVP,
                                          hasReplyBy: $hasReplyBy, replyBy: $replyBy)
                        }
                    }
                    if setup != .plan { PlanWhenSection(hasTime: $hasTime, meetTime: $meetTime) }
                }

                if let errorMessage {
                    Section { Text(errorMessage).foregroundStyle(Theme.danger) }
                        .listRowBackground(Theme.surface)
                }
            }
            .listSectionSpacing(.compact)
            .scrollContentBackground(.hidden)
        .scrollDismissesKeyboard(.interactively)
            .background(Theme.night)
            .sensoryFeedback(Haptic.tick, trigger: setup)
            .onChange(of: setup) {
                if isSingle && selected.count > 1 { selected = Array(selected.prefix(1)) }
            }
            // Don't lose your picks to a stray swipe.
            .interactiveDismissDisabled(!selected.isEmpty || !potluckItems.isEmpty)
            // From a spin: "I'll pick" with that place, ready to set a time and send.
            .onAppear {
                if let startingPlace, selected.isEmpty {
                    modeChosen = true
                    setup = .plan
                    selected = [startingPlace]
                }
            }
            .sensoryFeedback(Haptic.commit, trigger: startTaps)
            .navigationTitle("New group plan")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
            }
            .safeAreaInset(edge: .bottom) { if modeChosen { bottomBar } }
            .sheet(isPresented: $showPicker) { pickerSheet }
            .sheet(item: $createdPlan, onDismiss: finishPlan) { plan in
                ActivityView(items: [planMessage(plan)])
                    .presentationDetents([.medium, .large])
                    .ignoresSafeArea()
            }
        }
        .presentationBackground(Theme.night)
    }

    // MARK: Sections

    /// The four ways to decide, each with a line saying what it means.
    private var modeSection: some View {
        Section {
            ForEach(SetupMode.allCases) { option in
                Button {
                    choose(option)
                } label: {
                    SetupModeRow(option: option, isOn: false)
                }
                .buttonStyle(.pressable)
            }
            Button {
                chooseOrder()
            } label: {
                PotluckModeRow(isOn: false, title: "Order together", icon: "bag", line: PotluckModeRow.orderLine)
            }
            .buttonStyle(.pressable)
            Button {
                choose(nil)
            } label: {
                PotluckModeRow(isOn: false)
            }
            .buttonStyle(.pressable)
        } header: {
            Text("What are you planning?")
        }
        .listRowBackground(Theme.surface)
    }

    private func modeChip(_ option: SetupMode) -> some View {
        ModeChip(title: option.title, icon: option.icon,
                 isOn: !isPotluck && !isOrder && setup == option) { choose(option) }
    }

    /// Picks a way to plan (nil: Potluck) and shrinks the list to chips.
    private func choose(_ option: SetupMode?) {
        withAnimation(.snappy) {
            if let option {
                setup = option
                isPotluck = false
            } else {
                isPotluck = true
            }
            isOrder = false
            modeChosen = true
        }
    }

    /// Order together: one place, chosen like "I'll pick".
    private func chooseOrder() {
        withAnimation(.snappy) {
            setup = .plan
            isPotluck = false
            isOrder = true
            modeChosen = true
        }
    }

    /// Order together: when orders close, pickup or delivery, and how friends pay you back.
    private var orderSections: some View {
        Group {
            Section {
                Toggle("Order by a time", isOn: $hasOrderBy)
                if hasOrderBy {
                    DatePicker("Orders close", selection: $orderBy, in: Date()..., displayedComponents: [.date, .hourAndMinute])
                }
                Picker("Getting it", selection: $pickupKind) {
                    ForEach(PickupKind.allCases, id: \.self) { Text($0.label).tag($0) }
                }
                .pickerStyle(.segmented)
            } header: {
                Text("The order")
            } footer: {
                Text(hasOrderBy
                     ? "Friends who haven’t ordered get a reminder 15 minutes before. You place it when you’re ready."
                     : "Friends can add orders until you place it.")
            }
            Section {
                Picker("Who’s paying?", selection: $orderCovered) {
                    Text("Split it").tag(false)
                    Text("It’s covered").tag(true)
                }
                .pickerStyle(.segmented)
            } header: {
                Text("Who’s paying?")
            } footer: {
                Text(orderCovered
                     ? "Nobody pays anyone back, like when the company’s buying. You can change this later."
                     : "Everyone pays back their share once you scan the receipt. You can change this later.")
            }
            if !orderCovered { Section {
                HStack {
                    Text("Venmo").foregroundStyle(Theme.text)
                    TextField("@username", text: $venmoHandle)
                        .multilineTextAlignment(.trailing)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                }
                HStack {
                    Text("Cash App").foregroundStyle(Theme.text)
                    TextField("$cashtag", text: $cashAppHandle)
                        .multilineTextAlignment(.trailing)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                }
            } header: {
                Text("Getting paid back")
            } footer: {
                if !venmoHandle.isEmpty && PayLinks.cleanHandle(venmoHandle, prefix: "@") == nil {
                    Text("That Venmo username has characters it can’t have.").foregroundStyle(Theme.danger)
                } else if !cashAppHandle.isEmpty && PayLinks.cleanHandle(cashAppHandle, prefix: "$") == nil {
                    Text("That $cashtag has characters it can’t have.").foregroundStyle(Theme.danger)
                } else {
                    Text("Optional. Once you scan the receipt, friends see what they owe with a button to pay you.")
                }
            } }
            Section {
                TextField("Note (optional)", text: $note, axis: .vertical)
            }
        }
        .listRowBackground(Theme.surface)
    }

    private var badHandle: Bool {
        guard !orderCovered else { return false }
        return (!venmoHandle.isEmpty && PayLinks.cleanHandle(venmoHandle, prefix: "@") == nil)
            || (!cashAppHandle.isEmpty && PayLinks.cleanHandle(cashAppHandle, prefix: "$") == nil)
    }

    /// After choosing: the ways to plan as chips (tap another to switch),
    /// with a line on what the chosen one means.
    private var modeChips: some View {
        Section {
            // Wrapped, not scrolled, so every choice (and which one is on) is in view.
            PotluckWrapLayout(spacing: 8) {
                // Ordered so the two lines come out about even, Potluck last:
                // Vote · I'll pick · Surprise us, then Spin our picks · Potluck.
                modeChip(.vote)
                modeChip(.plan)
                modeChip(.surprise)
                modeChip(.spin)
                ModeChip(title: "Potluck", icon: "fork.knife", isOn: isPotluck) { choose(nil) }
                ModeChip(title: "Order together", icon: "bag", isOn: isOrder) { chooseOrder() }
            }
            .listRowInsets(EdgeInsets(top: 12, leading: 16, bottom: 12, trailing: 16))
            Text(isOrder ? PotluckModeRow.orderLine : isPotluck ? PotluckModeRow.line : setup.line)
                .font(Theme.body(13))
                .foregroundStyle(Theme.muted)
            if setup == .vote && !isPotluck && !isOrder {
                Picker("Voting closes", selection: $closesIn) {
                    Text("When I lock it in").tag(Int?.none)
                    Text("In 5 min").tag(Int?.some(5))
                    Text("In 15 min").tag(Int?.some(15))
                    Text("In 30 min").tag(Int?.some(30))
                }
            }
        }
        .listRowBackground(Theme.surface)
    }

    private var nameSection: some View {
        Section {
            TextField(isOrder ? GroupMode.order.defaultTitle : isPotluck ? GroupMode.potluck.defaultTitle : setup.defaultTitle,
                      text: $title)
        } header: {
            Text("Name")
        }
        .listRowBackground(Theme.surface)
    }

    /// What you've chosen, and a button that opens the place picker.
    private var placesSection: some View {
        Section {
            ForEach(selected) { place in
                HStack(spacing: 12) {
                    MonogramTile(name: place.name, category: place.category, size: 32)
                    VStack(alignment: .leading, spacing: 1) {
                        Text(place.name).font(Theme.body(15, .semibold)).foregroundStyle(Theme.text).lineLimit(1)
                        Text(place.category).font(Theme.body(12)).foregroundStyle(Theme.muted).lineLimit(1)
                    }
                    Spacer()
                    Button { toggle(place) } label: {
                        Image(systemName: "xmark.circle.fill").foregroundStyle(Theme.muted)
                    }
                    .buttonStyle(.pressable)
                    .accessibilityLabel("Remove \(place.name)")
                }
            }
            Button {
                // The picker starts at the usual area; keep what's saved on the plan in step.
                pickedArea = nil
                showPicker = true
            } label: {
                Label(addTitle, systemImage: selected.isEmpty ? "plus.circle.fill" : "magnifyingglass")
                    .font(Theme.body(15, .bold))
                    .foregroundStyle(Theme.accentText)
                    .frame(maxWidth: .infinity, minHeight: 44)
            }
            .disabled(setup == .vote && selected.count >= maxOptions)
        } header: {
            Text(placesHeader)
        } footer: {
            if setup == .vote {
                Text("Start with 2–\(Self.maxVoteOptions). Friends can suggest one each, up to \(GroupSession.maxOptions) in all.")
            } else if setup == .spin {
                Text("Friends add theirs from the link. You spin when everyone’s in.")
            }
        }
        .listRowBackground(Theme.surface)
    }

    private var groupFiltersSection: some View {
        Section {
            GroupFiltersRow(filters: $groupFilters)
        } footer: {
            if let place = picksBreakingFilters.first {
                Text("\(place.name) doesn’t fit these filters. Remove it or turn the filter off.")
                    .foregroundStyle(Theme.danger)
            } else {
                Text(groupFilters.isActive
                     ? "Friends can’t add places that break these. You can change them while it’s open."
                     : "Off unless you turn them on.")
            }
        }
        .listRowBackground(Theme.surface)
    }

    private var placesHeader: String {
        if isOrder { return "Ordering from" }
        switch setup {
        case .vote: return selected.isEmpty ? "Places" : "Places (\(selected.count) of \(maxOptions))"
        case .spin: return "Your pick"
        default: return "The place"
        }
    }

    private var addTitle: String {
        if isOrder { return selected.isEmpty ? "Choose the restaurant" : "Change the restaurant" }
        switch setup {
        case .vote: return selected.isEmpty ? "Add places" : "Add more"
        case .spin: return selected.isEmpty ? "Choose your pick" : "Change your pick"
        default: return selected.isEmpty ? "Choose the place" : "Change the place"
        }
    }

    /// The full picker (search, nearby with filters, your lists), in its own sheet.
    private var pickerSheet: some View {
        NavigationStack {
            PickerSheetContent(
                center: model.center,
                centerName: model.locationName,
                favorites: savedPlaces(in: .favorites),
                interested: savedPlaces(in: .interested),
                startingFilters: PlacePickerFilters(model.searchArea),
                startingNearby: model.places,
                rules: rules,
                search: model.placeSearch,
                selected: selected,
                maxOptions: maxOptions,
                isSingle: isSingle,
                title: addTitle,
                groupFilters: usesGroupFilters && groupFilters.isSet ? groupFilters : nil,
                onAreaChange: { pickedArea = $0 },
                onTap: { place in
                    toggle(place)
                    if isSingle && selected.contains(place) { showPicker = false }
                },
                onDone: { showPicker = false }
            )
        }
        .presentationBackground(Theme.night)
    }

    // MARK: Potluck

    private var potluckSuggestions: [String] {
        PotluckBoard(potluckItems.map { PotluckItem(id: $0.name, name: $0.name, addedBy: "", addedByID: "") }).suggestions(limit: 10)
    }

    @ViewBuilder
    private var potluckSections: some View {
        Section {
            DatePicker("Date & time", selection: $meetTime, in: Date()...,
                       displayedComponents: [.date, .hourAndMinute])
            TextField("Address", text: $address, axis: .vertical)
                .textContentType(.fullStreetAddress)
                .lineLimit(1...3)
        } header: {
            Text("When & where")
        } footer: {
            Text("Everyone in the potluck sees the address.")
        }
        .listRowBackground(Theme.surface)

        Section {
            ForEach(Array(potluckItems.enumerated()), id: \.offset) { index, item in
                HStack(spacing: 12) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(item.name)
                            .font(Theme.body(16, .semibold))
                            .foregroundStyle(Theme.text)
                        if item.spots > 1 {
                            Text("\(item.spots) people each bring one")
                                .font(Theme.body(12))
                                .foregroundStyle(Theme.muted)
                        }
                    }
                    Spacer()
                    spotsMenu(index)
                    Button {
                        potluckItems.remove(at: index)
                    } label: {
                        Image(systemName: "xmark.circle.fill").foregroundStyle(Theme.muted)
                    }
                    .buttonStyle(.pressable)
                    .accessibilityLabel("Remove \(item.name)")
                }
            }
            HStack(spacing: 10) {
                TextField("Add a dish or item…", text: $newPotluckItem)
                    .submitLabel(.done)
                    .onSubmit { addPotluckItem(newPotluckItem) }
                Button("Add") { addPotluckItem(newPotluckItem) }
                    .font(Theme.body(15, .bold))
                    .foregroundStyle(Theme.accentText)
                    .disabled(PotluckItem.cleanName(newPotluckItem).isEmpty)
            }
            if !potluckSuggestions.isEmpty {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        ForEach(potluckSuggestions, id: \.self) { dish in
                            Chip(label: dish, isSelected: false) { addPotluckItem(dish) }
                        }
                    }
                    .padding(.vertical, 2)
                }
            }
        } header: {
            Text(potluckItems.isEmpty ? "What’s needed" : "What’s needed (\(potluckItems.count))")
        } footer: {
            Text("Friends claim these. Name the dish (“Mashed potatoes”), or keep it loose (“A dessert”). Need more than one? Tap ×1 to make it “Desserts × 3”, and each person says what they’re bringing. You can add more later.")
        }
        .listRowBackground(Theme.surface)

        Section {
            Toggle("Guests can add their own", isOn: potluckItems.isEmpty ? .constant(true) : $allowsExtras)
                .tint(Theme.saffron)
                .disabled(potluckItems.isEmpty)
        } footer: {
            Text(potluckItems.isEmpty
                 ? "No list? That’s fine. Everyone just says what they’re bringing, and you’ll see it all in one place."
                 : "Like “I’m bringing deviled eggs”. Extras show up apart from your list.")
        }
        .listRowBackground(Theme.surface)

        Section {
            TextField("Optional, like “Bring a container for leftovers”", text: $note, axis: .vertical)
                .lineLimit(1...4)
        } header: {
            Text("Note for the group")
        }
        .listRowBackground(Theme.surface)

        Section {
            Label {
                VStack(alignment: .leading, spacing: 2) {
                    Text("Add a co-organizer")
                        .font(Theme.body(15, .semibold))
                        .foregroundStyle(Theme.text)
                    Text("Once friends join, you can make up to \(GroupSession.maxCoHosts) of them co-organizers from Who’s coming. Co-organizers can change the list, the time, and the address.")
                        .font(Theme.body(13))
                        .foregroundStyle(Theme.muted)
                        .fixedSize(horizontal: false, vertical: true)
                }
            } icon: {
                Image(systemName: "person.2.badge.gearshape.fill").foregroundStyle(Theme.accentText)
            }
        }
        .listRowBackground(Theme.surface)
    }

    private func addPotluckItem(_ text: String) {
        let clean = PotluckItem.cleanName(text)
        newPotluckItem = ""
        guard !clean.isEmpty, potluckItems.count < PotluckItem.maxItems else { return }
        let key = PotluckBoard.matchKey(clean)
        guard !potluckItems.contains(where: { PotluckBoard.matchKey($0.name) == key }) else { return }
        potluckItems.append(PotluckDraft(name: clean))
    }

    /// The tucked-away "×1": tap it to let several people each bring one.
    private func spotsMenu(_ index: Int) -> some View {
        let spots = potluckItems.indices.contains(index) ? potluckItems[index].spots : 1
        return Menu {
            Picker("How many people bring one?", selection: Binding(
                get: { potluckItems.indices.contains(index) ? potluckItems[index].spots : 1 },
                set: { if potluckItems.indices.contains(index) { potluckItems[index].spots = $0 } })) {
                Text("Just one").tag(1)
                ForEach(2...PotluckItem.maxSpots, id: \.self) { Text("\($0) people").tag($0) }
            }
        } label: {
            Text("×\(spots)")
                .font(Theme.body(14, .bold))
                .foregroundStyle(spots > 1 ? Theme.onSaffron : Theme.muted)
                .padding(.horizontal, 10)
                .frame(minHeight: 30)
                .background(spots > 1 ? Theme.saffron : Theme.surfaceHigh, in: Capsule())
        }
        .accessibilityLabel(spots > 1 ? "\(spots) people each bring one" : "How many people bring one")
    }

    private func createPotluck(displayName: String) {
        startTaps += 1
        isCreating = true
        errorMessage = nil
        // Something typed but not added yet still counts.
        addPotluckItem(newPotluckItem)
        Task {
            defer { isCreating = false }
            do {
                let session = try await GroupService.shared.createPotluck(
                    title: groupTitle, meetTime: meetTime, address: address, note: note,
                    allowsExtras: allowsExtras || potluckItems.isEmpty, items: potluckItems, displayName: displayName)
                // Share the invite first; onCreated runs when the sheet closes.
                sessionBeingShared = session
                createdPlan = session
            } catch {
                errorMessage = GroupService.message(for: error)
            }
        }
    }

    private func createOrder(displayName: String) {
        guard let place = selected.first else { return }
        startTaps += 1
        isCreating = true
        errorMessage = nil
        Task {
            defer { isCreating = false }
            do {
                let session = try await GroupService.shared.createOrder(
                    title: groupTitle, place: place, orderBy: hasOrderBy ? orderBy : nil, meetTime: nil,
                    kind: pickupKind, covered: orderCovered, venmo: venmoHandle, cashApp: cashAppHandle,
                    note: note, displayName: displayName)
                // Share the link first; onCreated runs when the sheet closes.
                sessionBeingShared = session
                createdPlan = session
            } catch {
                errorMessage = GroupService.message(for: error)
            }
        }
    }

    // MARK: Start

    /// Where things stand, and Start (greyed out with the reason until ready).
    private var bottomBar: some View {
        VStack(spacing: 8) {
            Text(statusLine)
                .font(Theme.body(13, .semibold))
                .foregroundStyle(Theme.muted)
                .lineLimit(1)
            Button { create() } label: {
                HStack(spacing: 8) {
                    if isCreating { ProgressView().tint(Theme.onSaffron) }
                    Text(isPotluck || isOrder ? "Create & invite" : setup.startTitle)
                }
                .font(Theme.display(17))
                .foregroundStyle(canCreate ? Theme.onSaffron : Theme.muted)
                .frame(maxWidth: .infinity, minHeight: 52)
                .background(canCreate ? Theme.saffron : Theme.surfaceHigh,
                            in: RoundedRectangle(cornerRadius: 18, style: .continuous))
            }
            .buttonStyle(.pressable)
            .disabled(!canCreate || isCreating)
        }
        .padding(.horizontal, 16)
        .padding(.top, 10)
        .padding(.bottom, 6)
        .frame(maxWidth: .infinity)
        .background(Theme.night)
        .animation(.snappy, value: canCreate)
    }

    /// What's missing, or what you're about to start.
    private var statusLine: String {
        if isOrder {
            guard let place = selected.first else { return "Choose where you’re ordering from" }
            if hasOrderBy && orderBy.timeIntervalSinceNow <= 60 { return "Pick an order-by time that hasn’t passed" }
            if badHandle { return "Check your Venmo or Cash App" }
            return hasOrderBy ? "\(place.name) · orders close \(MeetTimes.label(for: orderBy))" : place.name
        }
        if isPotluck {
            if meetTime.timeIntervalSinceNow <= 0 { return "Pick a time that hasn’t passed" }
            if address.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty { return "Add the address" }
            let count = potluckItems.count
            return count == 0 ? MeetTimes.label(for: meetTime)
                : "\(plural(count, "thing")) on the list · \(MeetTimes.label(for: meetTime))"
        }
        if setup != .plan && hasTime && meetTime.timeIntervalSinceNow <= 0 { return "Pick a time that hasn’t passed" }
        if !picksBreakingFilters.isEmpty { return "A place doesn’t fit your group filters" }
        switch setup {
        case .vote:
            if selected.count < 2 { return "Add at least 2 places" }
            return "\(selected.count) places to vote on"
        case .spin:
            return selected.first.map { "Your pick: \($0.name)" } ?? "Choose your pick to start"
        case .surprise:
            if isLoadingWheel && wheel.isEmpty { return "Finding places nearby…" }
            if wheel.count < 2 { return "Need 2+ places nearby. Try a bigger radius." }
            return "\(wheel.count) places on the wheel"
        case .plan:
            guard let place = selected.first else { return "Choose the place to send the plan" }
            if meetTime.timeIntervalSinceNow <= 0 { return "Pick a time that hasn’t passed" }
            return "\(place.name) · \(MeetTimes.label(for: meetTime))"
        }
    }

    private var canCreate: Bool {
        if isOrder {
            return selected.count == 1 && (!hasOrderBy || orderBy.timeIntervalSinceNow > 60) && !badHandle
        }
        if isPotluck {
            return meetTime.timeIntervalSinceNow > 0
                && !address.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
        }
        if setup != .plan && hasTime && meetTime.timeIntervalSinceNow <= 0 { return false }
        if !picksBreakingFilters.isEmpty { return false }
        switch setup {
        case .vote: return selected.count >= 2
        case .spin: return selected.count >= 1
        case .surprise: return wheel.count >= 2 && !isLoadingWheel
        case .plan: return selected.count == 1 && meetTime.timeIntervalSinceNow > 0
        }
    }

    /// What you typed, or the default name.
    private var groupTitle: String {
        let typed = title.trimmingCharacters(in: .whitespacesAndNewlines)
        if typed.isEmpty {
            return isOrder ? GroupMode.order.defaultTitle : isPotluck ? GroupMode.potluck.defaultTitle : setup.defaultTitle
        }
        return String(typed.prefix(60))
    }

    private func toggle(_ place: Place) {
        if let index = selected.firstIndex(of: place) {
            selected.remove(at: index)
        } else if isSingle {
            selected = [place]  // one pick: tapping another swaps it
        } else if selected.count < maxOptions {
            selected.append(place)
        }
    }

    /// What goes to the group chat: the plan, the time, the note, and the link.
    private func planMessage(_ plan: GroupSession) -> String {
        if plan.isPotluck || plan.isOrder {
            var text = GroupWording.inviteText(plan)
            if let url = GroupLinks.webURL(sessionID: plan.id, host: AppConfig.webHost) { text += "\n\(url.absoluteString)" }
            return text
        }
        guard let winner = plan.winner else { return plan.title }
        return GroupLobbyView.planText(plan, winner: winner, note: plan.note)
    }

    /// The share sheet closed (sent or not): on to the plan, where "Send
    /// everyone the plan" is still there if they backed out.
    private func finishPlan() {
        guard let session = sessionBeingShared else { return }
        sessionBeingShared = nil
        onCreated(session)
    }

    /// Where everyone else's picker starts: the area you picked here, else
    /// where you're searching. ("Near you" would mean them, so it gets a real name.)
    private func groupArea(creatorName: String) -> GroupArea? {
        let chosen = setup == .surprise ? surpriseArea : pickedArea
        if let chosen { return chosen.groupArea }
        guard model.hasLocation else { return nil }
        let name = model.isUsingCurrentLocation
            ? (model.location.placeName ?? model.currentCity ?? "\(creatorName)’s area")
            : model.locationName
        return GroupArea(name: name, latitude: model.center.latitude, longitude: model.center.longitude)
    }

    private func create() {
        guard let name = Identity.displayName, canCreate else { return }
        if isPotluck { return createPotluck(displayName: name) }
        if isOrder { return createOrder(displayName: name) }
        startTaps += 1
        isCreating = true
        errorMessage = nil
        let mode = setup.groupMode
        let isPlan = setup == .plan
        let places = setup == .surprise ? wheel : selected
        Task {
            defer { isCreating = false }
            do {
                let session = try await GroupService.shared.createSession(
                    title: groupTitle,
                    mode: mode,
                    // Surprise us: the rows say "added by the wheel", not you.
                    options: places.map { GroupOption(place: $0, addedBy: setup == .surprise ? "the wheel" : name) },
                    closesInMinutes: setup == .vote ? closesIn : nil,
                    displayName: name,
                    area: groupArea(creatorName: name),
                    meetTime: isPlan || hasTime ? meetTime : nil,
                    note: isPlan ? note : nil,
                    asksRSVP: isPlan && asksRSVP,
                    rsvpBy: isPlan && asksRSVP && hasReplyBy ? PlanSetupRows.clampedReplyBy(replyBy, meetTime: meetTime) : nil,
                    surprise: setup == .surprise,
                    expectedCount: nil,
                    groupFilters: usesGroupFilters ? groupFilters : nil
                )
                if session.mode == .plan {
                    // Share first; onCreated runs when the sheet closes.
                    sessionBeingShared = session
                    createdPlan = session
                } else {
                    onCreated(session)
                }
            } catch {
                errorMessage = error.localizedDescription
            }
        }
    }
}

/// The place picker in its own sheet: search, nearby with filters, your
/// lists. One-pick modes close it as soon as you choose.
private struct PickerSheetContent: View {
    let center: CLLocationCoordinate2D
    let centerName: String
    let favorites: [Place]
    let interested: [Place]
    let startingFilters: PlacePickerFilters
    let startingNearby: [Place]
    let rules: Randomizer.Rules
    let search: PlaceSearching
    let selected: [Place]
    let maxOptions: Int
    let isSingle: Bool
    let title: String
    var groupFilters: GroupFilters?
    var onAreaChange: (PickerArea?) -> Void
    var onTap: (Place) -> Void
    var onDone: () -> Void

    @State private var query = ""
    @State private var detail: Place?

    var body: some View {
        Form {
            GroupPlacePicker(
                query: query,
                center: center,
                centerName: centerName,
                favorites: favorites,
                interested: interested,
                startingFilters: startingFilters,
                startingNearby: startingNearby,
                rules: rules,
                groupFilters: groupFilters,
                search: search,
                accessory: { .check(isOn: selected.contains($0)) },
                isDisabled: { !isSingle && !selected.contains($0) && selected.count >= maxOptions },
                onAreaChange: onAreaChange,
                onShowDetail: { detail = $0 },
                onTap: onTap
            )
        }
        .placeDetail($detail) { place in
            let isOn = selected.contains(place)
            return PlaceDetailPick(
                title: isOn ? "Take it off" : (isSingle ? "Choose this place" : "Add to the plan"),
                systemImage: isOn ? "minus" : "plus",
                blockedReason: groupFilters?.rule(name: place.name, category: place.category)
                    .map { "Not allowed in this group (\($0))" },
                isDisabled: !isOn && !isSingle && selected.count >= maxOptions
            ) { onTap(place) }
        }
        .listSectionSpacing(.compact)
        .scrollContentBackground(.hidden)
        .scrollDismissesKeyboard(.interactively)
        .background(Theme.night)
        .searchable(text: $query, placement: .navigationBarDrawer(displayMode: .always),
                    prompt: "Search restaurants or cravings")
        .navigationTitle(title)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            // Picking several: one Done, at the bottom with the count. Picking
            // one: tapping it closes the picker, and this is the way out.
            if isSingle {
                ToolbarItem(placement: .confirmationAction) { Button("Done", action: onDone).bold() }
            }
        }
        // Done stays reachable when iOS 26's search field covers the nav bar.
        .safeAreaInset(edge: .bottom) {
            if !isSingle {
                Button(action: onDone) {
                    Text(selected.isEmpty ? "Done" : "Done · \(selected.count) of \(maxOptions)")
                        .font(Theme.display(17))
                        .foregroundStyle(Theme.onSaffron)
                        .frame(maxWidth: .infinity, minHeight: 52)
                        .background(Theme.saffron, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
                }
                .buttonStyle(.pressable)
                .padding(.horizontal, 16)
                .padding(.vertical, 10)
                .background(Theme.night)
            }
        }
    }
}

/// "Potluck" in the list of ways to start a plan (looks like `SetupModeRow`).
private struct PotluckModeRow: View {
    let isOn: Bool
    var title = "Potluck"
    var icon = "fork.knife"
    var line = Self.line

    static let line = "Everyone plans what to bring to the potluck"
    static let orderLine = "Everyone adds what they want; you place one order and split the bill"

    var body: some View {
        HStack(spacing: 12) {
            Image(systemName: icon)
                .font(.system(size: 16, weight: .semibold))
                .foregroundStyle(isOn ? Theme.onSaffron : Theme.accentText)
                .frame(width: 36, height: 36)
                .background(isOn ? Theme.saffron : Theme.accentSoft,
                            in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 2) {
                Text(title)
                    .font(Theme.body(16, .semibold))
                    .foregroundStyle(Theme.text)
                Text(line)
                    .font(Theme.body(13))
                    .foregroundStyle(Theme.muted)
                    .fixedSize(horizontal: false, vertical: true)
            }
            Spacer(minLength: 8)
            Image(systemName: isOn ? "checkmark.circle.fill" : "circle")
                .font(.system(size: 20))
                .foregroundStyle(isOn ? Theme.saffron : Theme.muted.opacity(0.4))
                .accessibilityHidden(true)
        }
        .padding(.vertical, 4)
        .contentShape(Rectangle())
    }
}

/// A way to plan, as a chip (after you've chosen one).
private struct ModeChip: View {
    let title: String
    let icon: String
    let isOn: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            // Spelled out (not a Label) and fixed in size: inside a Form, a
            // Label in a custom layout lost its text and stretched tall.
            HStack(spacing: 6) {
                Image(systemName: icon)
                    .font(.system(size: 13, weight: .semibold))
                    .accessibilityHidden(true)
                Text(title)
                    .font(Theme.body(14, .semibold))
                    .lineLimit(1)
            }
            .fixedSize()
            .padding(.horizontal, 14)
            .frame(height: 38)
            .foregroundStyle(isOn ? Theme.onSaffron : Theme.text)
            .background(isOn ? Theme.saffron : Theme.surfaceHigh, in: Capsule())
        }
        .buttonStyle(.pressable)
        .accessibilityAddTraits(isOn ? .isSelected : [])
    }
}
