import SwiftUI
import SwiftData
import PickerCore

/// A potluck (1.3): when and where, what's still needed, who's bringing
/// what, and what isn't needed anymore. Friends claim a dish with one tap or
/// bring an extra of their own (when the host allows it). Hosts (the creator
/// and up to 3 co-hosts, called "co-organizers") edit the list and the details.
///
/// Shown in place of the group screen for potlucks (`GroupLobbyView` hands
/// over its `LiveSession`, so nothing is fetched twice).
struct PotluckView: View {
    let live: LiveSession

    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL
    @Query(sort: \HomeRecipe.createdAt, order: .reverse) private var recipes: [HomeRecipe]

    @State private var potluck: LivePotluck
    @State private var showExtraSheet = false
    @State private var notNeededItem: PotluckItem?
    @State private var renamingItem: PotluckItem?
    @State private var renameText = ""
    @State private var showAddToList = false
    @State private var newItemText = ""
    @State private var showDetails = false
    @State private var showPeople = false
    @State private var confirmEnd = false
    @State private var confirmLeave = false
    @State private var showNamePrompt = false
    /// Something tapped before you'd set a name: done once you have.
    @State private var afterName: (() -> Void)?
    @State private var errorMessage: String?
    @State private var working: Set<String> = []
    @State private var calendarAdded = false
    @State private var commitTaps = 0
    @State private var removeTaps = 0
    /// Once it starts, the list is locked (see `GroupSession.potluckStarted`).
    @State private var isLocked = false
    // Categories: taking a spot ("What are you bringing?") or changing what's in yours.
    @State private var spotCategory: PotluckItem?
    @State private var editingSpot: PotluckItem?
    @State private var spotText = ""
    @State private var spotsItem: PotluckItem?
    @State private var personalLink: URL?
    @State private var gettingLink = false

    init(live: LiveSession) {
        self.live = live
        _potluck = State(initialValue: LivePotluck(sessionID: live.sessionID))
    }

    private var me: String? { GroupService.shared.currentUserID }
    /// Everyone's names as they are now (someone may have changed theirs
    /// since they claimed a dish).
    private var currentNames: [String: String] {
        Dictionary(live.members.map { ($0.id, $0.name) }, uniquingKeysWith: { first, _ in first })
    }
    private var board: PotluckBoard { potluck.board.withCurrentNames(currentNames) }

    private func creatorName(_ session: GroupSession) -> String {
        currentNames[session.createdBy] ?? session.createdByName
    }

    private func isHost(_ session: GroupSession) -> Bool {
        guard let me else { return false }
        return session.isHost(me)
    }

    var body: some View {
        content
            .background(Theme.night)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar(.hidden, for: .tabBar)  // the floating pill replaces it
            .toolbar { toolbarMenu }
            .safeAreaInset(edge: .bottom) { bottomBar }
            .floatingTabBarClearance()
            .task {
                await live.start()
                await potluck.start()
                // Opening it with a name joins: you hear about new dishes and a new
                // time, and it stays in Recent. (No name yet: you join when you claim.)
                if Identity.displayName != nil {
                    try? await GroupService.shared.joinIfNeeded(sessionID: live.sessionID)
                }
            }
            .task(id: live.session?.meetTime) {
                // Locks the list the moment it starts, even with the screen open.
                guard let session = live.session, session.isPotluck, let meet = session.meetTime else {
                    isLocked = false
                    return
                }
                isLocked = session.potluckStarted()
                let wait = meet.timeIntervalSinceNow
                if wait > 0 {
                    try? await Task.sleep(for: .seconds(wait))
                    if !Task.isCancelled { isLocked = true }
                }
            }
            .onAppear { OnScreenPlan.sessionID = live.sessionID }
            .onDisappear { if OnScreenPlan.sessionID == live.sessionID { OnScreenPlan.sessionID = nil } }
            .sensoryFeedback(Haptic.commit, trigger: commitTaps)
            .sensoryFeedback(Haptic.destructive, trigger: removeTaps)
            .modifier(PotluckDialogs(view: self, recipeNames: recipes.map(\.name)))
    }

    // MARK: Content

    @ViewBuilder
    private var content: some View {
        if let session = live.session {
            ScrollView {
                VStack(alignment: .leading, spacing: 18) {
                    header(session)
                    hero(session)
                    actions(session)
                    if let me, !board.mine(me).isEmpty { mineCard(me: me) }
                    if live.isOwner && session.coHosts.isEmpty && !isLocked { plannersCard }
                    suggestionsSection(session)
                    neededSection(session)
                    if !isLocked {
                        if session.takesExtras || isHost(session) { extraButton(session) }
                        // Extras off: guests can still suggest something for the organizers to add.
                        else { dashedExtraButton("Suggest something we need") }
                    }
                    if isOpenPotluck && !session.takesExtras && !isHost(session) && !isLocked { waitingForListCard }
                    bringingSection(session)
                    notNeededSection(session)
                    if let note = session.trimmedNote { noteCard(note, by: creatorName(session)) }
                }
                .padding(.horizontal, 16)
                .padding(.bottom, 120)
            }
            .scrollDismissesKeyboard(.interactively)
        } else if live.isGone {
            StateCard(icon: "flag.checkered",
                      title: "This potluck has ended",
                      message: "The organizer ended it, or it no longer exists.",
                      action: ("Back to Group", { SharedCache.forgetSession(live.sessionID); dismiss() }))
                .padding(.top, 40)
                .padding(.horizontal, 16)
        } else {
            GroupPlanSkeleton()
                .padding(.horizontal, 16)
        }
    }

    // MARK: Header

    private func header(_ session: GroupSession) -> some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(alignment: .top) {
                VStack(alignment: .leading, spacing: 6) {
                    SectionLabel(text: "Potluck")
                    Text(session.title)
                        .font(Theme.display(32))
                        .foregroundStyle(Theme.text)
                        .fixedSize(horizontal: false, vertical: true)
                }
                Spacer()
                VStack(spacing: 2) {
                    Text("CODE").font(Theme.body(10, .bold)).foregroundStyle(Theme.muted)
                    Text(JoinCode.display(session.joinCode))
                        .font(Theme.code(17))
                        .foregroundStyle(Theme.text)
                        .textSelection(.enabled)
                }
                .padding(.horizontal, 12)
                .padding(.vertical, 8)
                .overlay(RoundedRectangle(cornerRadius: 14)
                    .strokeBorder(style: StrokeStyle(lineWidth: 1, dash: [4]))
                    .foregroundStyle(Theme.muted.opacity(0.5)))
            }

            HStack(spacing: 12) {
                Button { showPeople = true } label: {
                    HStack(spacing: 12) {
                        if !live.members.isEmpty {
                            AvatarStack(names: live.members.map(\.name), size: 38, ring: Theme.surface)
                        }
                        VStack(alignment: .leading, spacing: 2) {
                            Text(live.members.count == 1 ? "1 in the potluck" : "\(live.members.count) in the potluck")
                                .font(Theme.body(15, .semibold))
                                .foregroundStyle(Theme.text)
                            Text(hostsLine(session))
                                .font(Theme.body(13))
                                .foregroundStyle(Theme.muted)
                                .lineLimit(2)
                        }
                        Spacer(minLength: 0)
                    }
                    .contentShape(Rectangle())
                }
                .buttonStyle(.pressable)
                .accessibilityHint("Shows who’s coming")
                if let url = GroupLinks.webURL(sessionID: session.id, host: AppConfig.webHost) {
                    ShareLink(item: url,
                              subject: Text(session.title),
                              message: Text(GroupWording.inviteText(session))) {
                        Image(systemName: "square.and.arrow.up")
                            .font(Theme.body(17, .semibold))
                            .foregroundStyle(Theme.text)
                            .frame(width: 44, height: 44)
                            .background(Theme.surfaceHigh, in: Circle())
                    }
                    .accessibilityLabel("Invite friends")
                }
            }
            .padding(14)
            .card()
        }
        .padding(.top, 8)
    }

    /// "Organized by Chip", "Organized by Chip & Sam", "Organized by Chip, Sam & Jo".
    private func hostsLine(_ session: GroupSession) -> String {
        let planners = session.coHosts.compactMap { id in
            live.members.first { $0.id == id }?.name
        }
        let host = "Organized by " + creatorName(session)
        return planners.isEmpty ? host : host + ", with " + Self.joined(planners)
    }

    static func joined(_ names: [String]) -> String {
        switch names.count {
        case 0: return ""
        case 1: return names[0]
        default: return names.dropLast().joined(separator: ", ") + " & " + (names.last ?? "")
        }
    }

    // MARK: Hero

    private func hero(_ session: GroupSession) -> some View {
        TimelineView(.periodic(from: .now, by: 30)) { context in
            VStack(alignment: .leading, spacing: 16) {
                if let meet = session.meetTime {
                    HStack(alignment: .top, spacing: 8) {
                        VStack(alignment: .leading, spacing: 4) {
                            Text(meet > context.date ? "STARTS IN" : "STARTED")
                                .font(Theme.body(11, .bold))
                                .tracking(1.8)
                                .foregroundStyle(Theme.saffron)
                            Text(Self.countdown(to: meet, now: context.date))
                                .font(Theme.display(46))
                                .tracking(-2)
                                .foregroundStyle(Theme.onInk)
                                .lineLimit(1)
                                .minimumScaleFactor(0.6)
                        }
                        Spacer(minLength: 8)
                        VStack(alignment: .trailing, spacing: 4) {
                            Text(meet.formatted(.dateTime.weekday(.abbreviated).month(.abbreviated).day()))
                                .font(Theme.display(19))
                                .foregroundStyle(Theme.onInk)
                            Text(meet.formatted(date: .omitted, time: .shortened))
                                .font(Theme.body(13, .medium))
                                .foregroundStyle(Theme.onInkMuted)
                        }
                    }
                    .accessibilityElement(children: .combine)
                }
                if let address = session.trimmedAddress {
                    Label {
                        Text(address).fixedSize(horizontal: false, vertical: true)
                    } icon: {
                        Image(systemName: "house.fill").foregroundStyle(Theme.saffron)
                    }
                    .font(Theme.body(14, .medium))
                    .foregroundStyle(Theme.onInkMuted)
                }
                if let line = board.progressLine {
                    VStack(spacing: 8) {
                        HStack {
                            Text(line)
                            Spacer()
                            if let needed = board.neededLine {
                                Text(needed).foregroundStyle(Theme.onInkMuted)
                            }
                        }
                        .font(Theme.body(13, .semibold))
                        .foregroundStyle(Theme.onInk)
                        GeometryReader { geo in
                            ZStack(alignment: .leading) {
                                Capsule().fill(Color.white.opacity(0.12))
                                Capsule().fill(Theme.saffron)
                                    .frame(width: max(0, min(1, board.progress)) * geo.size.width)
                            }
                        }
                        .frame(height: 8)
                        .accessibilityHidden(true)
                    }
                } else {
                    // No list (an open potluck): count what people are bringing instead.
                    Text(openLine)
                        .font(Theme.body(13, .semibold))
                        .foregroundStyle(Theme.onInk)
                }
            }
            .padding(22)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Theme.ink, in: RoundedRectangle(cornerRadius: Theme.Radius.hero, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: Theme.Radius.hero, style: .continuous)
                .strokeBorder(Color.white.opacity(0.06)))
        }
    }

    /// "18d 6h", "5h 20m", "42 min", "Now".
    static func countdown(to date: Date, now: Date) -> String {
        let left = Int(date.timeIntervalSince(now))
        if left <= 0 { return "Now" }
        if left >= 86_400 { return "\(left / 86_400)d \((left % 86_400) / 3600)h" }
        if left >= 3600 { return "\(left / 3600)h \((left % 3600) / 60)m" }
        return "\(max(1, left / 60)) min"
    }

    // MARK: You're bringing

    /// What you claimed, which spot, a nudge for a TBD spot, and your reminders.
    private func mineCard(me: String) -> some View {
        let mine = board.mine(me)
        let reminder = live.members.first { $0.id == me }?.reminder ?? .both
        return VStack(alignment: .leading, spacing: 12) {
            HStack(alignment: .firstTextBaseline) {
                Text("YOU’RE BRINGING")
                    .font(Theme.body(11, .bold))
                    .tracking(1.8)
                    .foregroundStyle(Theme.saffron)
                Spacer()
                Text(mine.count == 1 ? "1 thing" : "\(mine.count) things")
                    .font(Theme.body(13))
                    .foregroundStyle(Theme.onInkMuted)
            }
            ForEach(mine) { item in mineRow(item) }
            if !isLocked {
                Rectangle().fill(Color.white.opacity(0.1)).frame(height: 1)
                Menu {
                    Picker("Remind me", selection: Binding(get: { reminder }, set: { setReminder($0) })) {
                        ForEach(PotluckReminder.allCases, id: \.self) { Text($0.label).tag($0) }
                    }
                } label: {
                    HStack(spacing: 10) {
                        Image(systemName: reminder == .off ? "bell.slash" : "bell")
                            .accessibilityHidden(true)
                        Text(reminder.line)
                            .frame(maxWidth: .infinity, alignment: .leading)
                        Text("Change")
                            .font(Theme.body(14, .bold))
                            .foregroundStyle(Theme.saffron)
                    }
                    .font(Theme.body(14, .medium))
                    .foregroundStyle(Theme.onInk)
                    .frame(minHeight: 44)
                    .contentShape(Rectangle())
                }
                .accessibilityLabel("Reminders: \(reminder.label)")
                .accessibilityHint("Choose when you get a reminder with what you’re bringing")
            }
        }
        .padding(18)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Theme.ink, in: RoundedRectangle(cornerRadius: Theme.Radius.hero, style: .continuous))
        .overlay(RoundedRectangle(cornerRadius: Theme.Radius.hero, style: .continuous)
            .strokeBorder(Color.white.opacity(0.06)))
    }

    private func mineRow(_ item: PotluckItem) -> some View {
        HStack(spacing: 12) {
            Image(systemName: item.isTBD ? "questionmark" : "fork.knife")
                .font(.system(size: 14, weight: .bold))
                .foregroundStyle(Theme.saffron)
                .frame(width: 34, height: 34)
                .background(Color.white.opacity(0.08), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 2) {
                Text(item.isTBD ? "\(board.category(of: item)?.name ?? item.name) · TBD" : item.name)
                    .font(Theme.body(16, .semibold))
                    .foregroundStyle(Theme.onInk)
                Text(mineDetail(item))
                    .font(Theme.body(13))
                    .foregroundStyle(Theme.onInkMuted)
            }
            Spacer(minLength: 8)
            if item.isTBD && !isLocked {
                Button("Say which") { startEditSpot(item) }
                    .font(Theme.body(14, .bold))
                    .foregroundStyle(Theme.onSaffron)
                    .padding(.horizontal, 14)
                    .frame(minHeight: 36)
                    .background(Theme.saffron, in: Capsule())
                    .buttonStyle(.pressable)
                    .accessibilityLabel("Say what you’re bringing for \(board.category(of: item)?.name ?? item.name)")
            }
        }
    }

    /// "Desserts · spot 2 of 3", "From the list", or "Your own addition".
    private func mineDetail(_ item: PotluckItem) -> String {
        if let category = board.category(of: item) {
            if let spot = board.spotPosition(item) { return "\(category.name) · spot \(spot.index) of \(spot.total)" }
            return category.name
        }
        return item.extra ? "Your own addition" : "From the list"
    }

    // MARK: Suggestions

    /// Organizers see every suggestion (add it, or not needed); guests see their own until it's decided.
    @ViewBuilder
    private func suggestionsSection(_ session: GroupSession) -> some View {
        let host = isHost(session)
        let shown = board.suggested.filter { host || $0.addedByID == me }
        if !shown.isEmpty {
            VStack(alignment: .leading, spacing: 10) {
                SectionLabel(text: host ? "Suggestions · \(shown.count)" : "Your suggestions")
                VStack(spacing: 0) {
                    ForEach(Array(shown.enumerated()), id: \.element.id) { index, item in
                        if index > 0 { Divider().overlay(Theme.hairline).padding(.leading, 16) }
                        suggestionRow(item, host: host)
                    }
                }
                .padding(.vertical, 4)
                .card()
            }
        }
    }

    private func suggestionRow(_ item: PotluckItem, host: Bool) -> some View {
        let who = currentNames[item.addedByID] ?? item.addedBy
        let note = item.trimmedReason.map { "“\($0)”" }
        let detail = host ? [who, note].compactMap { $0 }.joined(separator: ": ")
                          : ["Waiting for an organizer", note].compactMap { $0 }.joined(separator: " · ")
        return VStack(alignment: .leading, spacing: 10) {
            VStack(alignment: .leading, spacing: 2) {
                Text(item.name)
                    .font(Theme.body(16, .bold))
                    .foregroundStyle(Theme.text)
                Text(detail)
                    .font(Theme.body(13))
                    .foregroundStyle(Theme.muted)
                    .fixedSize(horizontal: false, vertical: true)
            }
            if host {
                HStack(spacing: 8) {
                    Button("Add to the list") { acceptSuggestion(item) }
                        .buttonStyle(.sleek(.saffron, height: 44))
                    Button("Not needed") { declineSuggestion(item) }
                        .buttonStyle(.sleek(.plain, height: 44))
                }
                .disabled(working.contains(item.id))
            } else if !isLocked {
                Button("Take back") { declineSuggestion(item) }
                    .font(Theme.body(14, .bold))
                    .foregroundStyle(Theme.accentText)
                    .frame(minHeight: 44)
                    .buttonStyle(.pressable)
                    .disabled(working.contains(item.id))
                    .accessibilityLabel("Take back your suggestion of \(item.name)")
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal, 16)
        .padding(.vertical, 12)
    }

    /// The creator and co-organizers.
    private var organizers: Set<String> {
        guard let session = live.session else { return [] }
        return Set([session.createdBy] + session.coHosts)
    }

    // MARK: Directions and calendar

    private func actions(_ session: GroupSession) -> some View {
        HStack(spacing: 10) {
            Button {
                if let url = Self.directionsURL(session) { openURL(url) }
            } label: {
                Label("Directions", systemImage: "location.north.fill")
            }
            .buttonStyle(.sleek(.ink, height: 54))
            .disabled(session.trimmedAddress == nil)

            if let meet = session.meetTime, meet.timeIntervalSinceNow > -15 * 60 {
                Button {
                    addToCalendar(session, meetTime: meet)
                } label: {
                    Label(calendarAdded ? "Added" : "Calendar",
                          systemImage: calendarAdded ? "checkmark.circle.fill" : "calendar.badge.plus")
                }
                .buttonStyle(.sleek(.plain, height: 54))
                .disabled(calendarAdded)
            }
        }
    }

    static func directionsURL(_ session: GroupSession) -> URL? {
        guard let address = session.trimmedAddress else { return nil }
        var components = URLComponents(string: "https://maps.apple.com/")
        components?.queryItems = [URLQueryItem(name: "daddr", value: address)]
        return components?.url
    }

    // MARK: Still needed

    @ViewBuilder
    private func neededSection(_ session: GroupSession) -> some View {
        let needed = board.stillNeeded
        let host = isHost(session)
        if !needed.isEmpty || host || isLocked {
            VStack(alignment: .leading, spacing: 10) {
                HStack {
                    SectionLabel(text: "Still needed")
                    Spacer()
                    if host {
                        Button {
                            newItemText = ""
                            showAddToList = true
                        } label: {
                            Label("Add item", systemImage: "plus")
                                .font(Theme.body(14, .bold))
                                .foregroundStyle(Theme.accentText)
                                .frame(minHeight: 32)
                        }
                        .buttonStyle(.pressable)
                    }
                }
                if isLocked {
                    Label("The potluck has started, so the list is locked.", systemImage: "lock.fill")
                        .font(Theme.body(14, .medium))
                        .foregroundStyle(Theme.muted)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(16)
                        .card()
                }
                if needed.isEmpty && !isLocked {
                    Text(board.listed.isEmpty
                         ? "No list, so everyone just says what they’re bringing. Want specific dishes? Add them here, or a category like “Desserts × 3”."
                         : "Everything’s claimed. Nice.")
                        .font(Theme.body(14))
                        .foregroundStyle(Theme.muted)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding(16)
                        .card()
                } else {
                    VStack(spacing: 0) {
                        ForEach(Array(needed.enumerated()), id: \.element.id) { index, item in
                            if index > 0 { Divider().overlay(Theme.hairline).padding(.leading, 16) }
                            neededRow(item, session: session)
                        }
                    }
                    .padding(.vertical, 4)
                    .card()
                }
            }
        }
    }

    private func neededRow(_ item: PotluckItem, session: GroupSession) -> some View {
        HStack(spacing: 10) {
            VStack(alignment: .leading, spacing: 2) {
                Text(item.name)
                    .font(Theme.body(16, .bold))
                    .foregroundStyle(Theme.text)
                Text(neededDetail(item))
                    .font(Theme.body(13))
                    .foregroundStyle(Theme.muted)
            }
            Spacer(minLength: 8)
            if !isLocked { claimButton(item) }
            if isHost(session) { hostMenu(item, session: session) }
        }
        .padding(.leading, 16)
        .padding(.trailing, isHost(session) ? 4 : 16)
        .padding(.vertical, 10)
    }

    /// No list, and the host turned off guests adding their own.
    private var waitingForListCard: some View {
        Label("The organizer hasn’t added what’s needed yet. Check back soon.", systemImage: "clock")
            .font(Theme.body(14, .medium))
            .foregroundStyle(Theme.muted)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(16)
            .card()
    }

    /// No list: everyone just brings something.
    private var isOpenPotluck: Bool { board.listed.isEmpty }

    /// "3 people are bringing something", for a potluck with no list.
    private var openLine: String {
        let people = Set(board.bringing.compactMap(\.claimedByID)).count
        switch people {
        case 0: return "No list. Everyone brings what they like."
        case 1: return "1 person is bringing something"
        default: return "\(people) people are bringing something"
        }
    }

    /// "Up for grabs", "Up for grabs · suggested by Sam", or for a category "2 of 3 · 1 spot open".
    private func neededDetail(_ item: PotluckItem) -> String {
        guard item.isCategory else {
            let base = isLocked ? "Nobody claimed it" : "Up for grabs"
            return board.suggester(of: item, organizers: organizers).map { "\(base) · suggested by \($0)" } ?? base
        }
        let total = item.spots ?? 1
        let open = board.openSpots(in: item)
        let taken = total - open
        let spots = open == 1 ? "1 spot open" : "\(open) spots open"
        return taken == 0 ? spots : "\(taken) of \(total) · \(spots)"
    }

    private func claimButton(_ item: PotluckItem) -> some View {
            Button {
                withName {
                    if item.isCategory { startSpot(in: item) } else { claim(item) }
                }
            } label: {
                Group {
                    if working.contains(item.id) {
                        ProgressView().tint(Theme.onSaffron)
                    } else {
                        Text("Claim")
                    }
                }
                .font(Theme.body(14, .bold))
                .foregroundStyle(Theme.onSaffron)
                .padding(.horizontal, 16)
                .frame(minWidth: 72, minHeight: 38)
                .background(Theme.saffron, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
            }
            .buttonStyle(.pressable)
            .disabled(working.contains(item.id))
            .accessibilityLabel("Claim \(item.name)")
    }

    // MARK: Who's bringing what

    @ViewBuilder
    private func bringingSection(_ session: GroupSession) -> some View {
        let bringing = board.bringing
        if !bringing.isEmpty {
            VStack(alignment: .leading, spacing: 10) {
                SectionLabel(text: "Who’s bringing what")
                VStack(spacing: 0) {
                    ForEach(Array(bringing.enumerated()), id: \.element.id) { index, item in
                        if index > 0 { Divider().overlay(Theme.hairline).padding(.leading, 64) }
                        bringingRow(item, session: session)
                    }
                }
                .padding(.vertical, 4)
                .card()
            }
        }
    }

    private func bringingRow(_ item: PotluckItem, session: GroupSession) -> some View {
        let who = item.claimedBy ?? "Someone"
        let mine = item.claimedByID != nil && item.claimedByID == me
        let host = isHost(session)
        // After it starts, guests can't change anything; hosts can still tidy.
        let canGiveBack = mine && !isLocked
        let canRenameExtra = item.extra && item.addedByID == me && !isLocked
        let hasMenu = host || canGiveBack || canRenameExtra
        return HStack(spacing: 12) {
            PersonDot(name: who, size: 36)
            VStack(alignment: .leading, spacing: 2) {
                Text(board.label(for: item))
                    .font(Theme.body(15, .semibold))
                    .foregroundStyle(Theme.text)
                Text(bringingDetail(item, session: session, mine: mine))
                    .font(Theme.body(13))
                    .foregroundStyle(Theme.muted)
            }
            Spacer(minLength: 8)
            if hasMenu {
                Menu {
                    if item.isSpot && mine && !isLocked {
                        Button(item.isTBD ? "Say what you’re bringing" : "Change what you’re bringing",
                               systemImage: "pencil") { startEditSpot(item) }
                    }
                    if canGiveBack {
                        Button("Not bringing it",
                               systemImage: "arrow.uturn.backward") { giveBack(item) }
                    } else if host && !mine {
                        Button(item.isSpot ? "Open this spot back up" : "Clear who’s bringing it",
                               systemImage: "arrow.uturn.backward") { giveBack(item) }
                    }
                    if (host && !item.isSpot) || canRenameExtra {
                        Button("Edit name", systemImage: "pencil") { startRename(item) }
                    }
                    if host && !item.isSpot {
                        Button("Not needed anymore", systemImage: "minus.circle") { notNeededItem = item }
                        Button("Remove from the list", systemImage: "trash", role: .destructive) { remove(item) }
                    }
                } label: {
                    Image(systemName: "ellipsis")
                        .font(.system(size: 17, weight: .semibold))
                        .foregroundStyle(Theme.muted)
                        .frame(width: 40, height: 44)
                        .contentShape(Rectangle())
                }
                .accessibilityLabel("Options for \(item.name)")
            }
        }
        .padding(.leading, 16)
        .padding(.trailing, hasMenu ? 4 : 16)
        .padding(.vertical, 10)
    }

    /// "Chip · Organizer", "Sam · Co-organizer", "You", "Rob · Extra".
    private func bringingDetail(_ item: PotluckItem, session: GroupSession, mine: Bool) -> String {
        var parts = [mine ? "You" : (item.claimedBy ?? "Someone")]
        if let id = item.claimedByID {
            if id == session.createdBy { parts.append("Organizer") } else if session.coHosts.contains(id) { parts.append("Co-organizer") }
        }
        if item.extra && !isOpenPotluck { parts.append("Extra") }
        // "Sam · Desserts" (a TBD spot already says it in its name).
        if let category = board.category(of: item), !item.isTBD { parts.append(category.name) }
        return parts.joined(separator: " · ")
    }

    /// For the creator until they've picked someone: you can get help.
    private var plannersCard: some View {
        Button { showPeople = true } label: {
            HStack(spacing: 12) {
                Image(systemName: "person.2.badge.gearshape.fill")
                    .font(.system(size: 17, weight: .semibold))
                    .foregroundStyle(Theme.accentText)
                    .frame(width: 38, height: 38)
                    .background(Theme.accentSoft, in: RoundedRectangle(cornerRadius: 11, style: .continuous))
                    .accessibilityHidden(true)
                VStack(alignment: .leading, spacing: 2) {
                    Text("Want a co-organizer?")
                        .font(Theme.body(15, .semibold))
                        .foregroundStyle(Theme.text)
                    Text(live.members.count > 1
                         ? "Make up to \(GroupSession.maxCoHosts) people co-organizers. They can change the list, time, and address."
                         : "Once friends join, make up to \(GroupSession.maxCoHosts) of them co-organizers to help with the list.")
                        .font(Theme.body(13))
                        .foregroundStyle(Theme.muted)
                        .fixedSize(horizontal: false, vertical: true)
                }
                Spacer(minLength: 4)
                Image(systemName: "chevron.right")
                    .font(.system(size: 13, weight: .semibold))
                    .foregroundStyle(Theme.muted)
            }
            .padding(14)
            .card()
            .contentShape(Rectangle())
        }
        .buttonStyle(.pressable)
        .accessibilityHint("Shows who’s coming, where you can choose co-organizers")
    }

    @ViewBuilder
    private func extraButton(_ session: GroupSession) -> some View {
        if isOpenPotluck {
            // No list: this is the main thing to do.
            Button {
                withName { showExtraSheet = true }
            } label: {
                Label(me.map { board.mine($0).isEmpty } ?? true ? "Say what you’re bringing" : "Bring something else too",
                      systemImage: "plus")
            }
            .buttonStyle(.sleek(.saffron, height: 54))
        } else {
            // Guests can bring it or suggest it; organizers just bring it.
            dashedExtraButton(isHost(session) ? "Bring something else" : "Add to the potluck")
        }
    }

    private func dashedExtraButton(_ title: String) -> some View {
        Button {
            withName { showExtraSheet = true }
        } label: {
            Label(title, systemImage: "plus")
                .font(Theme.body(15, .bold))
                .foregroundStyle(Theme.accentText)
                .frame(maxWidth: .infinity, minHeight: 50)
                .overlay(RoundedRectangle(cornerRadius: 16, style: .continuous)
                    .strokeBorder(Theme.muted.opacity(0.35), style: StrokeStyle(lineWidth: 1.5, dash: [5])))
                .contentShape(Rectangle())
        }
        .buttonStyle(.pressable)
    }

    // MARK: Not needed anymore

    @ViewBuilder
    private func notNeededSection(_ session: GroupSession) -> some View {
        let items = board.notNeeded
        if !items.isEmpty {
            VStack(alignment: .leading, spacing: 10) {
                SectionLabel(text: "Not needed anymore")
                VStack(spacing: 0) {
                    ForEach(Array(items.enumerated()), id: \.element.id) { index, item in
                        if index > 0 { Divider().overlay(Theme.hairline).padding(.leading, 16) }
                        notNeededRow(item, session: session)
                    }
                }
                .padding(.vertical, 4)
                .card()
            }
        }
    }

    private func notNeededRow(_ item: PotluckItem, session: GroupSession) -> some View {
        HStack(spacing: 10) {
            VStack(alignment: .leading, spacing: 2) {
                Text(item.name)
                    .font(Theme.body(15, .semibold))
                    .strikethrough()
                    .foregroundStyle(Theme.muted)
                Text(notNeededDetail(item))
                    .font(Theme.body(13))
                    .foregroundStyle(Theme.muted)
                    .fixedSize(horizontal: false, vertical: true)
            }
            Spacer(minLength: 8)
            if isHost(session) {
                Button("Undo") { putBack(item) }
                    .font(Theme.body(14, .bold))
                    .foregroundStyle(Theme.accentText)
                    .frame(minWidth: 44, minHeight: 44)
                    .buttonStyle(.pressable)
                    .accessibilityLabel("Put \(item.name) back on the list")
            }
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 10)
        .accessibilityElement(children: .combine)
    }

    private func notNeededDetail(_ item: PotluckItem) -> String {
        var parts: [String] = []
        if let reason = item.trimmedReason { parts.append("“\(reason)”") }
        if let who = item.claimedBy { parts.append("\(item.claimedByID == me ? "You were" : "\(who) was") bringing it") }
        return parts.isEmpty ? "Taken off the list" : parts.joined(separator: " · ")
    }

    private func noteCard(_ note: String, by name: String) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            SectionLabel(text: "Note from \(name)")
            Text(note)
                .font(Theme.body(15, .medium))
                .foregroundStyle(Theme.text)
                .frame(maxWidth: .infinity, alignment: .leading)
                .padding(14)
                .background(Theme.surface, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
        }
    }

    // MARK: Host menu

    private func hostMenu(_ item: PotluckItem, session: GroupSession) -> some View {
        Menu {
            if !isLocked {
                if item.isCategory {
                    Button("Take a spot", systemImage: "checkmark") { withName { startSpot(in: item) } }
                } else {
                    Button("I’ll bring it", systemImage: "checkmark") { claim(item) }
                }
            }
            Button("Edit name", systemImage: "pencil") { startRename(item) }
            Button(item.isCategory ? "Change how many" : "Let several people bring one",
                   systemImage: "person.3") { spotsItem = item }
            // A category comes off whole (with its spots), so it's Remove only, like Android and the web.
            if !item.isCategory {
                Button("Not needed anymore", systemImage: "minus.circle") { notNeededItem = item }
            }
            Button("Remove from the list", systemImage: "trash", role: .destructive) { remove(item) }
        } label: {
            Image(systemName: "ellipsis")
                .font(.system(size: 17, weight: .semibold))
                .foregroundStyle(Theme.muted)
                .frame(width: 40, height: 44)
                .contentShape(Rectangle())
        }
        .accessibilityLabel("Options for \(item.name)")
    }

    // MARK: Toolbar and bottom bar

    @ToolbarContentBuilder
    private var toolbarMenu: some ToolbarContent {
        if let session = live.session {
            ToolbarItem(placement: .topBarTrailing) {
                Menu {
                    Button("Who’s coming", systemImage: "person.2") { showPeople = true }
                    Button("Open on your computer", systemImage: "laptopcomputer.and.iphone") { getPersonalLink() }
                    if isHost(session) {
                        Button("Edit details", systemImage: "pencil") { showDetails = true }
                    }
                    if live.isOwner {
                        Button("End potluck for everyone", systemImage: "xmark.circle", role: .destructive) {
                            confirmEnd = true
                        }
                    } else {
                        Button("Leave potluck", systemImage: "rectangle.portrait.and.arrow.right", role: .destructive) {
                            confirmLeave = true
                        }
                    }
                } label: {
                    Image(systemName: "ellipsis.circle")
                }
                .accessibilityLabel("Potluck options")
            }
        }
    }

    @ViewBuilder
    private var bottomBar: some View {
        if let session = live.session {
            ShareLink(item: Self.planText(session, board: board)) {
                Label("Send everyone the plan", systemImage: "paperplane.fill")
                    .font(Theme.display(17))
                    .foregroundStyle(Theme.onSaffron)
                    .frame(maxWidth: .infinity, minHeight: 56)
                    .background(Theme.saffron, in: RoundedRectangle(cornerRadius: 20, style: .continuous))
            }
            .simultaneousGesture(TapGesture().onEnded { commitTaps += 1 })
            .padding(.horizontal, 16)
            .padding(.vertical, 10)
            .background(Theme.night)
        }
    }

    /// For the group chat: when, where, what's still needed, and the link.
    static func planText(_ session: GroupSession, board: PotluckBoard) -> String {
        var text = "\(session.title): potluck"
        if let meet = session.meetTime { text += " \(MeetTimes.phrase(for: meet))" }
        if let address = session.trimmedAddress { text += " at \(address)" }
        text += "."
        let needed = board.stillNeeded.map { item in
            item.isCategory ? "\(item.name) (\(board.openSpots(in: item)) more)" : item.name
        }
        if !needed.isEmpty {
            let shown = needed.prefix(6).joined(separator: ", ")
            text += "\nStill needed: \(shown)\(needed.count > 6 ? " + \(needed.count - 6) more" : "")."
        }
        if let note = session.trimmedNote { text += "\nNote: \(note)" }
        if let url = GroupLinks.webURL(sessionID: session.id, host: AppConfig.webHost) {
            text += "\nClaim a dish: \(url.absoluteString)"
        }
        return text
    }

    // MARK: Actions

    /// Runs `action` now if you have a name, else after you type one.
    private func withName(_ action: @escaping () -> Void) {
        if Identity.displayName != nil {
            action()
        } else {
            afterName = action
            showNamePrompt = true
        }
    }

    fileprivate func namePromptDismissed() {
        let action = afterName
        afterName = nil
        if Identity.displayName != nil { action?() }
    }

    private func run(_ key: String, _ work: @escaping () async throws -> Void) {
        working.insert(key)
        Task {
            defer { working.remove(key) }
            do { try await work() } catch { errorMessage = GroupService.message(for: error) }
        }
    }

    private func claim(_ item: PotluckItem) {
        guard !lockedNow() else { return }
        commitTaps += 1
        let id = live.sessionID
        run(item.id) {
            try await GroupService.shared.claim(item, sessionID: id)
            // So you hear if it's not needed anymore, or the time changes.
            await PushTokens.requestGroupAlerts()
        }
    }

    /// True (and says so) if it has started and you're not a host.
    private func lockedNow(forGuestsOnly: Bool = false) -> Bool {
        guard let session = live.session, session.potluckStarted() else { return false }
        if forGuestsOnly, isHost(session) { return false }
        isLocked = true
        errorMessage = PotluckError.started.errorDescription
        return true
    }

    private func giveBack(_ item: PotluckItem) {
        guard !lockedNow(forGuestsOnly: true) else { return }
        let id = live.sessionID
        run(item.id) { try await GroupService.shared.giveBack(item, sessionID: id) }
    }

    private func startSpot(in category: PotluckItem) {
        guard !lockedNow() else { return }
        spotText = ""
        editingSpot = nil
        spotCategory = category
    }

    private func startEditSpot(_ spot: PotluckItem) {
        spotText = spot.isTBD ? "" : spot.name
        spotCategory = nil
        editingSpot = spot
    }

    fileprivate func saveSpot() {
        let what = spotText
        let id = live.sessionID
        if let spot = editingSpot {
            editingSpot = nil
            let categoryName = board.category(of: spot)?.name ?? spot.name
            run(spot.id) {
                try await GroupService.shared.editSpot(spot, bringing: what, categoryName: categoryName, sessionID: id)
            }
        } else if let category = spotCategory {
            spotCategory = nil
            guard board.openSpots(in: category) > 0 else {
                errorMessage = "Every spot in \(category.name) is taken."
                return
            }
            commitTaps += 1
            run(category.id) {
                try await GroupService.shared.claimSpot(in: category, bringing: what, sessionID: id)
                await PushTokens.requestGroupAlerts()
            }
        }
    }

    fileprivate func setSpots(_ item: PotluckItem, to count: Int) {
        if count <= 1 && !board.spots(in: item).isEmpty {
            errorMessage = "People already have spots in \(item.name). Open their spots back up first."
            return
        }
        let id = live.sessionID
        run(item.id) { try await GroupService.shared.setSpots(item, to: count, sessionID: id) }
    }

    /// Your personal link, to open the potluck on a laptop as you (not as someone new).
    private func getPersonalLink() {
        guard !gettingLink else { return }
        gettingLink = true
        let id = live.sessionID
        Task {
            defer { gettingLink = false }
            do {
                try await GroupService.shared.joinIfNeeded(sessionID: id)
                personalLink = try await GroupService.shared.personalLink(sessionID: id)
            } catch {
                errorMessage = "Couldn’t get your link. Check your connection and try again."
            }
        }
    }

    fileprivate func mergeMember(_ duplicateID: String, into keepID: String) {
        let id = live.sessionID
        run("merge") { try await GroupService.shared.mergeMember(duplicateID, into: keepID, sessionID: id) }
    }

    private func putBack(_ item: PotluckItem) {
        let id = live.sessionID
        run(item.id) { try await GroupService.shared.markNeeded(item, sessionID: id) }
    }

    private func remove(_ item: PotluckItem) {
        removeTaps += 1
        let id = live.sessionID
        run(item.id) { try await GroupService.shared.removeItem(item, sessionID: id) }
    }

    private func startRename(_ item: PotluckItem) {
        renameText = item.name
        renamingItem = item
    }

    fileprivate func saveRename() {
        guard let item = renamingItem else { return }
        let name = renameText
        renamingItem = nil
        let id = live.sessionID
        run(item.id) { try await GroupService.shared.renameItem(item, to: name, sessionID: id) }
    }

    fileprivate func saveNewListItem() {
        let name = newItemText
        guard !PotluckItem.cleanName(name).isEmpty else { return }
        let id = live.sessionID
        let count = potluck.items.count
        commitTaps += 1
        run("new") {
            try await GroupService.shared.addItem(name: name, sessionID: id, asHost: true, claim: false, count: count)
        }
    }

    fileprivate func addExtra(_ name: String, asHost: Bool) {
        guard !lockedNow() else { return }
        let id = live.sessionID
        let count = potluck.items.count
        commitTaps += 1
        run("extra") {
            // Always an extra (even a host's): something you offered to bring,
            // not something the potluck needs. Saying you can't bring it
            // takes it away rather than putting it on the list for someone else.
            try await GroupService.shared.addItem(name: name, sessionID: id, asHost: false, claim: true, count: count)
            await PushTokens.requestGroupAlerts()
        }
    }

    fileprivate func suggestItem(_ name: String, note: String) {
        guard !lockedNow() else { return }
        let id = live.sessionID
        let count = potluck.items.count
        commitTaps += 1
        run("extra") {
            try await GroupService.shared.suggest(name: name, note: note, sessionID: id, count: count)
            // So you hear whether it went on the list.
            await PushTokens.requestGroupAlerts()
        }
    }

    private func acceptSuggestion(_ item: PotluckItem) {
        commitTaps += 1
        let id = live.sessionID
        run(item.id) { try await GroupService.shared.acceptSuggestion(item, sessionID: id) }
    }

    private func declineSuggestion(_ item: PotluckItem) {
        let id = live.sessionID
        run(item.id) { try await GroupService.shared.declineSuggestion(item, sessionID: id) }
    }

    private func setReminder(_ choice: PotluckReminder) {
        let id = live.sessionID
        run("remind") {
            try await GroupService.shared.setReminder(choice, sessionID: id)
            if choice != .off { await PushTokens.requestGroupAlerts() }
        }
    }

    fileprivate func confirmNotNeeded(_ item: PotluckItem, reason: String) {
        let id = live.sessionID
        run(item.id) { try await GroupService.shared.markNotNeeded(item, reason: reason, sessionID: id) }
    }

    fileprivate func saveDetails(meetTime: Date, address: String, note: String, allowsExtras: Bool) {
        let id = live.sessionID
        run("details") {
            try await GroupService.shared.updatePotluck(sessionID: id, meetTime: meetTime, address: address,
                                                         note: note, allowsExtras: allowsExtras)
        }
    }

    fileprivate func setCoHost(_ memberID: String, isHost: Bool) {
        let id = live.sessionID
        run("hosts") { try await GroupService.shared.setCoHost(memberID, isHost: isHost, sessionID: id) }
    }

    private func addToCalendar(_ session: GroupSession, meetTime: Date) {
        let bringing = me.map { board.mine($0).map(\.name) } ?? []
        Task {
            do {
                try await CalendarExport.addPotluck(session: session, meetTime: meetTime, bringing: bringing)
                calendarAdded = true
            } catch {
                errorMessage = error.localizedDescription
            }
        }
    }

    fileprivate func endPotluck() {
        guard let session = live.session else { return }
        Task {
            do {
                live.stop()
                potluck.stop()
                try await GroupService.shared.endSession(session)
                dismiss()
            } catch {
                errorMessage = GroupService.message(for: error)
                await live.start()
                await potluck.start()
            }
        }
    }

    fileprivate func leavePotluck() {
        let id = live.sessionID
        Task {
            do {
                try await GroupService.shared.leaveSession(id)
                dismiss()
            } catch { errorMessage = GroupService.message(for: error) }
        }
    }

    // MARK: Dialogs (split out so the compiler can type-check the body quickly)

    private struct PotluckDialogs: ViewModifier {
        let view: PotluckView
        let recipeNames: [String]

        private var errorBinding: Binding<Bool> {
            Binding(get: { view.errorMessage != nil }, set: { if !$0 { view.errorMessage = nil } })
        }

        private var renameBinding: Binding<Bool> {
            Binding(get: { view.renamingItem != nil }, set: { if !$0 { view.renamingItem = nil } })
        }

        private var spotTitle: String {
            if view.editingSpot != nil { return "What are you bringing?" }
            return view.spotCategory?.name ?? ""
        }

        /// "That’s a general item. Which dessert are you bringing? 2 of 3 claimed."
        private var spotMessage: String {
            let later = "Not sure yet? Leave it blank. It shows as TBD and you can say later."
            guard let category = view.spotCategory else { return later }
            let taken = view.board.spots(in: category).count
            return "\(PotluckBoard.claimPrompt(category.name)) \(taken) of \(category.spots ?? 1) claimed.\n\n\(later)"
        }

        private var notNeededBinding: Binding<PotluckItem?> {
            Binding(get: { view.notNeededItem }, set: { view.notNeededItem = $0 })
        }

        func body(content: Content) -> some View {
            content
                .alert("Something went wrong", isPresented: errorBinding) {
                    Button("OK", role: .cancel) {}
                } message: {
                    Text(view.errorMessage ?? "")
                }
                .alert("Edit name", isPresented: renameBinding) {
                    TextField("Name", text: Binding(get: { view.renameText }, set: { view.renameText = $0 }))
                    Button("Save") { view.saveRename() }
                    Button("Cancel", role: .cancel) {}
                }
                .alert(spotTitle, isPresented: Binding(get: { view.spotCategory != nil || view.editingSpot != nil },
                                                       set: { if !$0 { view.spotCategory = nil; view.editingSpot = nil } })) {
                    TextField("Like “Brownies” (optional)", text: Binding(get: { view.spotText }, set: { view.spotText = $0 }))
                    Button(view.editingSpot == nil ? "Claim" : "Save") { view.saveSpot() }
                    Button("Cancel", role: .cancel) {}
                } message: {
                    Text(spotMessage)
                }
                .confirmationDialog(view.spotsItem.map { "How many people bring \($0.name)?" } ?? "",
                                    isPresented: Binding(get: { view.spotsItem != nil }, set: { if !$0 { view.spotsItem = nil } }),
                                    titleVisibility: .visible) {
                    if let item = view.spotsItem {
                        ForEach([1, 2, 3, 4, 5, 6, 8, 10], id: \.self) { count in
                            Button(count == 1 ? "Just one" : "\(count) people") { view.setSpots(item, to: count) }
                        }
                    }
                } message: {
                    Text("With more than one, each person takes a spot and says what they’re bringing, like “Desserts × 3”.")
                }
                .sheet(item: Binding(get: { view.personalLink.map(LinkBox.init) }, set: { if $0 == nil { view.personalLink = nil } })) { box in
                    PersonalLinkSheet(url: box.url)
                }
                .alert("Add to what’s needed", isPresented: Binding(get: { view.showAddToList },
                                                                     set: { view.showAddToList = $0 })) {
                    TextField("Like “Cranberry sauce”", text: Binding(get: { view.newItemText },
                                                                     set: { view.newItemText = $0 }))
                    Button("Add") { view.saveNewListItem() }
                    Button("Cancel", role: .cancel) {}
                } message: {
                    Text("Everyone in the potluck can claim it.")
                }
                .confirmationDialog("End this potluck?", isPresented: Binding(get: { view.confirmEnd },
                                                                                set: { view.confirmEnd = $0 }),
                                    titleVisibility: .visible) {
                    Button("End for everyone", role: .destructive) { view.endPotluck() }
                } message: {
                    Text("The list and the join code are deleted for everyone.")
                }
                .confirmationDialog("Leave this potluck?", isPresented: Binding(get: { view.confirmLeave },
                                                                                  set: { view.confirmLeave = $0 }),
                                    titleVisibility: .visible) {
                    Button("Leave", role: .destructive) { view.leavePotluck() }
                } message: {
                    Text("What you’re bringing goes back on the list. You can rejoin with the code.")
                }
                .sheet(isPresented: Binding(get: { view.showNamePrompt }, set: { view.showNamePrompt = $0 }),
                       onDismiss: { view.namePromptDismissed() }) {
                    NamePromptView { _ in view.showNamePrompt = false }
                        .presentationDetents([.height(300)])
                        .presentationBackground(Theme.night)
                }
                .sheet(isPresented: Binding(get: { view.showExtraSheet }, set: { view.showExtraSheet = $0 })) {
                    if let session = view.live.session {
                        PotluckExtraSheet(board: view.board,
                                          recipes: recipeNames,
                                          asHost: view.isHost(session),
                                          openPotluck: view.isOpenPotluck,
                                          canBring: session.takesExtras || view.isHost(session),
                                          canSuggest: !view.isHost(session),
                                          onSuggest: { name, note in view.suggestItem(name, note: note) }) { name in
                            view.addExtra(name, asHost: view.isHost(session))
                        }
                    }
                }
                .sheet(item: notNeededBinding) { item in
                    PotluckNotNeededSheet(item: item) { reason in view.confirmNotNeeded(item, reason: reason) }
                }
                .sheet(isPresented: Binding(get: { view.showDetails }, set: { view.showDetails = $0 })) {
                    if let session = view.live.session {
                        PotluckDetailsSheet(session: session) { meetTime, address, note, extras in
                            view.saveDetails(meetTime: meetTime, address: address, note: note, allowsExtras: extras)
                        }
                    }
                }
                .sheet(isPresented: Binding(get: { view.showPeople }, set: { view.showPeople = $0 })) {
                    if let session = view.live.session {
                        PotluckPeopleSheet(session: session, members: view.live.members, board: view.board,
                                           me: view.me, isCreator: view.live.isOwner,
                                           isHost: view.isHost(session),
                                           onSetHost: { memberID, makeHost in view.setCoHost(memberID, isHost: makeHost) },
                                           onMerge: { duplicate, keep in view.mergeMember(duplicate, into: keep) })
                    }
                }
        }
    }
}
