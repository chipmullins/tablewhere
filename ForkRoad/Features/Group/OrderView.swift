import SwiftUI
import PickerCore

/// Order together (1.5): the organizer picks where from; friends add what
/// they want; the organizer places one order, scans the receipt, and everyone
/// sees what they owe when the food's here.
///
/// Orders are private: a friend sees only their own; the organizer sees all.
/// Shown in place of the group screen (`GroupLobbyView` hands over its `LiveSession`).
struct OrderView: View {
    let live: LiveSession

    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL

    @State private var orders: LiveOrders
    // Your order, as you type it.
    @State private var draftText = ""
    @State private var draftPrice = ""
    @State private var draftNote = ""
    @State private var isEditing = false
    @State private var isSaving = false
    @State private var errorMessage: String?
    @State private var showNamePrompt = false
    @State private var afterName: (() -> Void)?
    @State private var confirmPlace = false
    @State private var confirmReopen = false
    @State private var confirmEnd = false
    @State private var confirmLeave = false
    @State private var confirmRemove = false
    @State private var showReceipt = false
    @State private var showArrived = false
    @State private var arrivedNote = ""
    @State private var copied = false
    @State private var commitTaps = 0
    @State private var removeTaps = 0
    /// Ticks each minute so "closes in 12 min" and the cutoff stay right.
    @State private var now = Date()

    @FocusState private var focused: Field?
    private enum Field { case text, price, note }

    init(live: LiveSession) {
        self.live = live
        _orders = State(initialValue: LiveOrders(sessionID: live.sessionID))
    }

    private var me: String? { GroupService.shared.currentUserID }
    private var myOrder: OrderEntry? { orders.mine(me) }

    var body: some View {
        content
            .background(Theme.night)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar(.hidden, for: .tabBar)
            .toolbar { toolbarMenu }
            .safeAreaInset(edge: .bottom) { bottomBar }
            .floatingTabBarClearance()
            .task {
                await live.start()
                await orders.start(asOrganizer: live.isOwner)
                if Identity.displayName != nil {
                    try? await GroupService.shared.joinIfNeeded(sessionID: live.sessionID)
                }
            }
            // The owner flag can arrive after the session loads.
            .task(id: live.isOwner) { await orders.start(asOrganizer: live.isOwner) }
            .task {
                while !Task.isCancelled {
                    try? await Task.sleep(for: .seconds(30))
                    now = Date()
                }
            }
            .onAppear { OnScreenPlan.sessionID = live.sessionID }
            .onDisappear {
                if OnScreenPlan.sessionID == live.sessionID { OnScreenPlan.sessionID = nil }
            }
            .sensoryFeedback(Haptic.commit, trigger: commitTaps)
            .sensoryFeedback(Haptic.destructive, trigger: removeTaps)
            .modifier(OrderDialogs(view: self))
    }

    // MARK: Content

    @ViewBuilder
    private var content: some View {
        if let session = live.session {
            ScrollView {
                VStack(alignment: .leading, spacing: 18) {
                    header(session)
                    placeCard(session)
                    StageCard(session: session, count: orderCount(session), now: now)
                    if live.isOwner {
                        if session.orderStage != .collecting && session.order?.splits != false { totalsCard(session) }
                        ordersSection(session)
                        if session.takesOrders(now: now) { waitingSection(session) }
                    } else {
                        if let myOrder, myOrder.shareCents != nil, session.order?.totalCents != nil, session.order?.splits != false {
                            OweCard(session: session, order: myOrder, organizer: organizerName(session)) { paid in
                                markPaid(userID: myOrder.userID, paid: paid)
                            }
                        }
                    }
                    myOrderCard(session)
                    if let note = session.trimmedNote { noteCard(note, by: organizerName(session)) }
                }
                .padding(.horizontal, 16)
                .padding(.bottom, 120)
            }
            .scrollDismissesKeyboard(.interactively)
        } else if live.isGone {
            StateCard(icon: "flag.checkered",
                      title: "This order has ended",
                      message: "The organizer ended it, or it no longer exists.",
                      action: ("Back to Group", { SharedCache.forgetSession(live.sessionID); dismiss() }))
                .padding(.top, 40)
        } else if let error = live.errorMessage {
            StateCard(icon: "wifi.exclamationmark", title: "Couldn’t load the order", message: error,
                      action: ("Try again", { Task { await live.retry() } }))
                .padding(.top, 40)
        } else {
            ProgressView().tint(Theme.saffron).frame(maxWidth: .infinity).padding(.top, 80)
        }
    }

    private func orderCount(_ session: GroupSession) -> Int {
        live.isOwner && orders.isLoaded ? orders.orders.count : (session.order?.orderedCount ?? 0)
    }

    private func organizerName(_ session: GroupSession) -> String {
        live.members.first { $0.id == session.createdBy }?.name ?? session.createdByName
    }

    // MARK: Header and place

    private func header(_ session: GroupSession) -> some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack(alignment: .top) {
                VStack(alignment: .leading, spacing: 6) {
                    SectionLabel(text: "Order together")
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
                if !live.members.isEmpty {
                    AvatarStack(names: live.members.map(\.name), size: 38, ring: Theme.surface)
                }
                VStack(alignment: .leading, spacing: 2) {
                    Text(plural(live.members.count, "person", "people") + " in")
                        .font(Theme.body(15, .semibold))
                        .foregroundStyle(Theme.text)
                    Text("Ordered by \(organizerName(session))")
                        .font(Theme.body(13))
                        .foregroundStyle(Theme.muted)
                }
                Spacer(minLength: 0)
                if let url = GroupLinks.webURL(sessionID: session.id, host: AppConfig.webHost) {
                    ShareLink(item: url, subject: Text(session.title), message: Text(GroupWording.inviteText(session))) {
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

    @ViewBuilder
    private func placeCard(_ session: GroupSession) -> some View {
        if let place = session.orderPlace {
            VStack(alignment: .leading, spacing: 12) {
                HStack(spacing: 12) {
                    MonogramTile(name: place.name, category: place.category, size: 44)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(place.name).font(Theme.body(17, .semibold)).foregroundStyle(Theme.text).lineLimit(2)
                        Text([place.category, session.order?.kind.label ?? "Pickup",
                              session.order?.covered == true ? "It’s covered" : nil].compactMap { $0 }.joined(separator: " · "))
                            .font(Theme.body(13)).foregroundStyle(Theme.muted)
                    }
                    Spacer(minLength: 0)
                }
                HStack(spacing: 8) {
                    if let phone = place.phoneNumber, let url = URL(string: "tel:" + phone.filter { "+0123456789".contains($0) }) {
                        smallButton("Call", "phone.fill") { openURL(url) }
                    }
                    if let site = place.websiteURL, let url = URL(string: site) {
                        smallButton(live.isOwner ? "Order online" : "Menu", "safari") { openURL(url) }
                    }
                    if session.order?.kind != .delivery,
                       let url = URL(string: "maps://?daddr=\(place.latitude),\(place.longitude)") {
                        smallButton("Directions", "arrow.triangle.turn.up.right.diamond.fill") { openURL(url) }
                    }
                }
            }
            .padding(14)
            .card()
        }
    }

    private func smallButton(_ title: String, _ icon: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Label(title, systemImage: icon)
                .font(Theme.body(13, .semibold))
                .foregroundStyle(Theme.text)
                .padding(.horizontal, 12)
                .frame(minHeight: 36)
                .background(Theme.surfaceHigh, in: Capsule())
        }
        .buttonStyle(.pressable)
    }

    // MARK: Your order

    @ViewBuilder
    private func myOrderCard(_ session: GroupSession) -> some View {
        let open = session.takesOrders(now: now)
        if let mine = myOrder, !isEditing {
            VStack(alignment: .leading, spacing: 10) {
                HStack {
                    SectionLabel(text: "Your order")
                    Spacer()
                    if open {
                        Button("Change") { startEditing(mine) }
                            .font(Theme.body(14, .semibold))
                            .foregroundStyle(Theme.accentText)
                    }
                }
                Text(mine.text).font(Theme.body(16)).foregroundStyle(Theme.text)
                    .fixedSize(horizontal: false, vertical: true)
                if let note = mine.note { Text(note).font(Theme.body(13)).foregroundStyle(Theme.muted) }
                if let price = mine.priceCents {
                    Text("About \(Money.format(price))").font(Theme.body(13)).foregroundStyle(Theme.muted)
                }
                if !mine.lines.isEmpty {
                    Divider().overlay(Theme.hairline)
                    ForEach(Array(mine.lines.enumerated()), id: \.offset) { _, line in
                        HStack {
                            Text((line.isModifier ? "  + " : "") + line.text)
                                .font(Theme.body(13)).foregroundStyle(Theme.muted)
                            Spacer()
                            Text(Money.format(line.cents)).font(Theme.body(13)).foregroundStyle(Theme.muted)
                        }
                    }
                }
                if open {
                    Button("Take my order back", role: .destructive) { confirmRemove = true }
                        .font(Theme.body(13, .semibold))
                } else if session.orderStage == .collecting {
                    Text("Orders are closed. \(organizerName(session)) is placing it.")
                        .font(Theme.body(13)).foregroundStyle(Theme.muted)
                }
            }
            .padding(16)
            .card()
        } else if open {
            orderForm(session)
        } else if !live.isOwner && orders.isLoaded {
            Text(session.orderStage == .collecting
                 ? "Orders are closed. Ask \(organizerName(session)) if it’s not too late."
                 : "You didn’t add an order this time.")
                .font(Theme.body(14))
                .foregroundStyle(Theme.muted)
                .padding(16)
                .frame(maxWidth: .infinity, alignment: .leading)
                .card()
        }
    }

    private func orderForm(_ session: GroupSession) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            SectionLabel(text: myOrder == nil ? (live.isOwner ? "Your own order" : "What do you want?") : "Change your order")
            TextField("Chicken burrito bowl, no beans, extra guac", text: $draftText, axis: .vertical)
                .lineLimit(2...5)
                .focused($focused, equals: .text)
                .font(Theme.body(16))
                .padding(12)
                .background(Theme.surfaceHigh, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                .onChange(of: draftText) { if draftText.count > OrderEntry.maxText { draftText = String(draftText.prefix(OrderEntry.maxText)) } }
            HStack(spacing: 10) {
                HStack(spacing: 4) {
                    Text("$").foregroundStyle(Theme.muted)
                    TextField("Price (optional)", text: $draftPrice)
                        .keyboardType(.decimalPad)
                        .focused($focused, equals: .price)
                }
                .padding(12)
                .background(Theme.surfaceHigh, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                TextField("Note (optional)", text: $draftNote)
                    .focused($focused, equals: .note)
                    .padding(12)
                    .background(Theme.surfaceHigh, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                    .onChange(of: draftNote) { if draftNote.count > OrderEntry.maxNote { draftNote = String(draftNote.prefix(OrderEntry.maxNote)) } }
            }
            .font(Theme.body(15))
            if !draftPrice.isEmpty && Money.parse(draftPrice) == nil {
                Text("Use a price like 12.50").font(Theme.body(12)).foregroundStyle(Theme.danger)
            }
            HStack {
                if isEditing {
                    Button("Cancel") { isEditing = false; focused = nil }
                        .font(Theme.body(15, .semibold))
                        .foregroundStyle(Theme.muted)
                }
                Spacer()
                Button { withName { saveOrder() } } label: {
                    HStack(spacing: 6) {
                        if isSaving { ProgressView().tint(Theme.onSaffron) }
                        Text(myOrder == nil ? "Add my order" : "Save")
                    }
                    .font(Theme.body(16, .bold))
                    .foregroundStyle(canSave ? Theme.onSaffron : Theme.muted)
                    .padding(.horizontal, 20)
                    .frame(minHeight: 46)
                    .background(canSave ? Theme.saffron : Theme.surfaceHigh, in: Capsule())
                }
                .buttonStyle(.pressable)
                .disabled(!canSave || isSaving)
            }
            Text(live.isOwner ? "Only you see everyone’s orders."
                 : "Only you and \(organizerName(session)) see your order.")
                .font(Theme.body(12))
                .foregroundStyle(Theme.muted)
        }
        .padding(16)
        .card()
    }

    private var canSave: Bool {
        !draftText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
            && (draftPrice.isEmpty || Money.parse(draftPrice) != nil)
    }

    private func startEditing(_ order: OrderEntry) {
        draftText = order.text
        draftPrice = order.priceCents.map { String(format: "%.2f", Double($0) / 100) } ?? ""
        draftNote = order.note ?? ""
        isEditing = true
        focused = .text
    }

    private func saveOrder() {
        isSaving = true
        let price = draftPrice.isEmpty ? nil : Money.parse(draftPrice)
        Task {
            defer { isSaving = false }
            do {
                try await GroupService.shared.saveMyOrder(sessionID: live.sessionID, text: draftText,
                                                          priceCents: price, note: draftNote)
                commitTaps += 1
                isEditing = false
                focused = nil
                draftText = ""; draftPrice = ""; draftNote = ""
            } catch {
                errorMessage = GroupService.message(for: error)
            }
        }
    }

    fileprivate func removeOrder() {
        Task {
            do {
                try await GroupService.shared.removeMyOrder(sessionID: live.sessionID)
                removeTaps += 1
            } catch { errorMessage = GroupService.message(for: error) }
        }
    }

    // MARK: Organizer

    private func ordersSection(_ session: GroupSession) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                SectionLabel(text: orders.orders.isEmpty ? "Orders" : "Orders (\(orders.orders.count))")
                Spacer()
                if !orders.orders.isEmpty {
                    Button {
                        UIPasteboard.general.string = Self.listText(session, orders: orders.orders)
                        copied = true
                        commitTaps += 1
                        Task { try? await Task.sleep(for: .seconds(2)); copied = false }
                    } label: {
                        Label(copied ? "Copied" : "Copy list", systemImage: copied ? "checkmark" : "doc.on.doc")
                            .font(Theme.body(13, .semibold))
                            .foregroundStyle(Theme.accentText)
                    }
                }
            }
            if orders.orders.isEmpty {
                Text(orders.isLoaded ? "No orders yet. Send the link so friends can add theirs." : "Loading…")
                    .font(Theme.body(14))
                    .foregroundStyle(Theme.muted)
                    .padding(16)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .card()
            } else {
                VStack(spacing: 0) {
                    ForEach(orders.orders) { order in
                        orderRow(order, session: session)
                        if order.id != orders.orders.last?.id { Divider().overlay(Theme.hairline).padding(.leading, 60) }
                    }
                }
                .card()
            }
        }
    }

    private func orderRow(_ order: OrderEntry, session: GroupSession) -> some View {
        let showsPaid = session.order?.totalCents != nil && session.order?.splits != false && order.userID != session.createdBy
        return HStack(alignment: .top, spacing: 12) {
            PersonDot(name: order.name, size: 36)
            VStack(alignment: .leading, spacing: 3) {
                HStack {
                    Text(order.userID == me ? "\(order.name) (you)" : order.name)
                        .font(Theme.body(15, .semibold)).foregroundStyle(Theme.text)
                    Spacer()
                    if let share = order.shareCents, session.order?.totalCents != nil {
                        Text(Money.format(share)).font(Theme.body(15, .semibold)).foregroundStyle(Theme.text)
                    } else if let price = order.priceCents {
                        Text("~" + Money.format(price)).font(Theme.body(13)).foregroundStyle(Theme.muted)
                    }
                }
                Text(order.text).font(Theme.body(14)).foregroundStyle(Theme.text)
                    .fixedSize(horizontal: false, vertical: true)
                    .textSelection(.enabled)
                if let note = order.note {
                    Text(note).font(Theme.body(13)).foregroundStyle(Theme.muted)
                }
                if showsPaid {
                    Button { markPaid(userID: order.userID, paid: !order.paid) } label: {
                        Label(order.paid ? "Paid" : "Mark paid",
                              systemImage: order.paid ? "checkmark.circle.fill" : "circle")
                            .font(Theme.body(13, .semibold))
                            .foregroundStyle(order.paid ? Theme.open : Theme.accentText)
                            .frame(minHeight: 32)
                    }
                    .buttonStyle(.pressable)
                    .accessibilityLabel(order.paid ? "\(order.name) paid. Tap to undo." : "Mark \(order.name) paid")
                }
            }
        }
        .padding(14)
    }

    /// Who's in but hasn't ordered (organizer, while it's open).
    @ViewBuilder
    private func waitingSection(_ session: GroupSession) -> some View {
        let ordered = Set(orders.orders.map(\.userID))
        let waiting = live.members.filter { $0.id != session.createdBy && !ordered.contains($0.id) }
        if !waiting.isEmpty {
            VStack(alignment: .leading, spacing: 10) {
                SectionLabel(text: "Still deciding")
                HStack(spacing: 12) {
                    AvatarStack(names: waiting.map(\.name), size: 32, ring: Theme.surface)
                    Text(PotluckView.joined(waiting.prefix(4).map(\.name)) + (waiting.count > 4 ? " + \(waiting.count - 4)" : ""))
                        .font(Theme.body(14)).foregroundStyle(Theme.text).lineLimit(2)
                    Spacer(minLength: 0)
                    ShareLink(item: Self.nudgeText(session, names: waiting.map(\.name))) {
                        Text("Nudge")
                            .font(Theme.body(14, .semibold))
                            .foregroundStyle(Theme.accentText)
                            .padding(.horizontal, 14)
                            .frame(minHeight: 36)
                            .background(Theme.accentSoft, in: Capsule())
                    }
                }
                .padding(14)
                .card()
            }
        }
    }

    /// After placing: the receipt and who's paid.
    @ViewBuilder
    private func totalsCard(_ session: GroupSession) -> some View {
        if let total = session.order?.totalCents {
            let owed = orders.orders.filter { $0.userID != session.createdBy }
            let paid = owed.filter(\.paid)
            let outstanding = owed.filter { !$0.paid }.reduce(0) { $0 + ($1.shareCents ?? 0) }
            VStack(alignment: .leading, spacing: 6) {
                SectionLabel(text: "Receipt")
                HStack(alignment: .firstTextBaseline) {
                    Text(Money.format(total)).font(Theme.display(28)).foregroundStyle(Theme.text)
                    Text(session.order?.splitEvenly == true ? "tax & tip split evenly" : "tax & tip by order size")
                        .font(Theme.body(13)).foregroundStyle(Theme.muted)
                }
                Text(owed.isEmpty ? "Nobody else ordered."
                     : paid.count == owed.count ? "Everyone’s paid you back."
                     : "\(paid.count) of \(owed.count) paid · \(Money.format(outstanding)) still to come")
                    .font(Theme.body(14, .semibold))
                    .foregroundStyle(paid.count == owed.count ? Theme.open : Theme.text)
                Button("Rescan or change the receipt") { showReceipt = true }
                    .font(Theme.body(13, .semibold))
                    .foregroundStyle(Theme.accentText)
                    .padding(.top, 4)
            }
            .padding(16)
            .frame(maxWidth: .infinity, alignment: .leading)
            .card()
        }
    }

    private func noteCard(_ note: String, by name: String) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            SectionLabel(text: "Note from \(name)")
            Text(note).font(Theme.body(15)).foregroundStyle(Theme.text)
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .card()
    }

    // MARK: Bottom bar

    @ViewBuilder
    private var bottomBar: some View {
        if let session = live.session, live.isOwner {
            VStack(spacing: 8) {
                switch session.orderStage {
                case .collecting:
                    bigButton(orders.orders.isEmpty ? "Place the order anyway" : "I placed the order", "checkmark.seal.fill",
                              enabled: true) { confirmPlace = true }
                case .placed:
                    if session.order?.splits == false {
                        bigButton("Food’s here", "bell.fill", enabled: true) { showArrived = true }
                    } else {
                        HStack(spacing: 10) {
                            bigButton(session.order?.totalCents == nil ? "Scan receipt" : "Receipt", "doc.text.viewfinder",
                                      enabled: !orders.orders.isEmpty, filled: session.order?.totalCents == nil) { showReceipt = true }
                            bigButton("Food’s here", "bell.fill", enabled: true,
                                      filled: session.order?.totalCents != nil) { showArrived = true }
                        }
                    }
                case .arrived:
                    // Prices can still go in after the food's here (and be changed).
                    if session.order?.splits != false && session.order?.totalCents == nil && !orders.orders.isEmpty {
                        bigButton("Add prices from the receipt", "doc.text.viewfinder", enabled: true) { showReceipt = true }
                    }
                }
            }
            .padding(.horizontal, 16)
            .padding(.vertical, 10)
            .background(Theme.night)
        }
    }

    private func bigButton(_ title: String, _ icon: String, enabled: Bool, filled: Bool = true,
                           action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Label(title, systemImage: icon)
                .font(Theme.display(17))
                .foregroundStyle(enabled && filled ? Theme.onSaffron : Theme.text)
                .frame(maxWidth: .infinity, minHeight: 56)
                .background(enabled && filled ? Theme.saffron : Theme.surfaceHigh,
                            in: RoundedRectangle(cornerRadius: 20, style: .continuous))
        }
        .buttonStyle(.pressable)
        .disabled(!enabled)
    }

    @ToolbarContentBuilder
    private var toolbarMenu: some ToolbarContent {
        if let session = live.session {
            ToolbarItem(placement: .topBarTrailing) {
                Menu {
                    if live.isOwner && session.orderStage == .placed && session.order?.totalCents == nil {
                        Button("Back to taking orders", systemImage: "arrow.uturn.backward") { confirmReopen = true }
                    }
                    if live.isOwner {
                        if session.order?.covered == true {
                            Button("Split the cost instead", systemImage: "person.2") { setCovered(false) }
                        } else {
                            Button("It’s covered (no split)", systemImage: "gift") { setCovered(true) }
                        }
                    }
                    if live.isOwner {
                        Button("End order for everyone", systemImage: "xmark.circle", role: .destructive) { confirmEnd = true }
                    } else {
                        Button("Leave", systemImage: "rectangle.portrait.and.arrow.right", role: .destructive) { confirmLeave = true }
                    }
                } label: {
                    Image(systemName: "ellipsis.circle")
                }
                .accessibilityLabel("Order options")
            }
        }
    }

    // MARK: Actions

    private func withName(_ action: @escaping () -> Void) {
        if Identity.displayName != nil {
            action()
        } else {
            afterName = action
            showNamePrompt = true
        }
    }

    fileprivate func namePromptDismissed() {
        guard Identity.displayName != nil, let action = afterName else { afterName = nil; return }
        afterName = nil
        action()
    }

    fileprivate func placeOrder() {
        Task {
            do {
                try await GroupService.shared.placeOrder(sessionID: live.sessionID)
                commitTaps += 1
            } catch { errorMessage = GroupService.message(for: error) }
        }
    }

    fileprivate func reopenOrders() {
        Task {
            do { try await GroupService.shared.reopenOrders(sessionID: live.sessionID) }
            catch { errorMessage = GroupService.message(for: error) }
        }
    }

    fileprivate func foodIsHere() {
        let note = arrivedNote
        Task {
            do {
                try await GroupService.shared.foodIsHere(sessionID: live.sessionID, note: note)
                commitTaps += 1
                arrivedNote = ""
            } catch { errorMessage = GroupService.message(for: error) }
        }
    }

    private func setCovered(_ covered: Bool) {
        Task {
            do {
                try await GroupService.shared.setCovered(sessionID: live.sessionID, covered: covered)
                commitTaps += 1
            } catch { errorMessage = GroupService.message(for: error) }
        }
    }

    private func markPaid(userID: String, paid: Bool) {
        Task {
            do {
                try await GroupService.shared.markPaid(sessionID: live.sessionID, userID: userID, paid: paid)
                commitTaps += 1
            } catch { errorMessage = GroupService.message(for: error) }
        }
    }

    fileprivate func endOrder() {
        guard let session = live.session else { return }
        Task {
            do {
                live.stop()
                orders.stop()
                try await GroupService.shared.endSession(session)
                dismiss()
            } catch {
                errorMessage = GroupService.message(for: error)
                await live.start()
                await orders.start(asOrganizer: true)
            }
        }
    }

    fileprivate func leave() {
        let id = live.sessionID
        Task {
            do {
                try await GroupService.shared.leaveSession(id)
                dismiss()
            } catch { errorMessage = GroupService.message(for: error) }
        }
    }

    // MARK: Text

    /// For calling it in or typing it into an app: who wants what.
    static func listText(_ session: GroupSession, orders: [OrderEntry]) -> String {
        var lines = ["\(session.orderPlace?.name ?? session.title) · \(plural(orders.count, "order"))"]
        for order in orders {
            var line = "• \(order.name): \(order.text)"
            if let note = order.note { line += " (\(note))" }
            lines.append(line)
        }
        return lines.joined(separator: "\n")
    }

    static func nudgeText(_ session: GroupSession, names: [String]) -> String {
        var text = "\(PotluckView.joined(names)): add what you want from \(session.orderPlace?.name ?? "the restaurant")"
        if let closes = session.closesAt { text += " by \(MeetTimes.label(for: closes))" }
        text += "!"
        if let url = GroupLinks.webURL(sessionID: session.id, host: AppConfig.webHost) { text += "\n\(url.absoluteString)" }
        return text
    }

    // MARK: Dialogs

    private struct OrderDialogs: ViewModifier {
        let view: OrderView

        private var errorBinding: Binding<Bool> {
            Binding(get: { view.errorMessage != nil }, set: { if !$0 { view.errorMessage = nil } })
        }

        func body(content: Content) -> some View {
            content
                .alert("Something went wrong", isPresented: errorBinding) {
                    Button("OK", role: .cancel) {}
                } message: {
                    Text(view.errorMessage ?? "")
                }
                .confirmationDialog("Placed the order?", isPresented: Binding(get: { view.confirmPlace }, set: { view.confirmPlace = $0 }),
                                    titleVisibility: .visible) {
                    Button("Yes, I placed it") { view.placeOrder() }
                } message: {
                    Text("Nobody can add or change an order after this. Everyone who ordered hears it’s placed.")
                }
                .confirmationDialog("Take orders again?", isPresented: Binding(get: { view.confirmReopen }, set: { view.confirmReopen = $0 }),
                                    titleVisibility: .visible) {
                    Button("Take orders again") { view.reopenOrders() }
                } message: {
                    Text("Friends can add and change orders until you place it.")
                }
                .confirmationDialog("End this order?", isPresented: Binding(get: { view.confirmEnd }, set: { view.confirmEnd = $0 }),
                                    titleVisibility: .visible) {
                    Button("End for everyone", role: .destructive) { view.endOrder() }
                } message: {
                    Text("Everyone’s orders and shares are deleted. This can’t be undone.")
                }
                .confirmationDialog("Leave this order?", isPresented: Binding(get: { view.confirmLeave }, set: { view.confirmLeave = $0 }),
                                    titleVisibility: .visible) {
                    Button("Leave", role: .destructive) { view.leave() }
                } message: {
                    Text("If it’s still taking orders, yours comes off. You can rejoin with the code.")
                }
                .confirmationDialog("Take your order back?", isPresented: Binding(get: { view.confirmRemove }, set: { view.confirmRemove = $0 }),
                                    titleVisibility: .visible) {
                    Button("Take it back", role: .destructive) { view.removeOrder() }
                }
                .alert("Food’s here?", isPresented: Binding(get: { view.showArrived }, set: { view.showArrived = $0 })) {
                    TextField("Where? (Front desk, kitchen…)", text: Binding(get: { view.arrivedNote }, set: { view.arrivedNote = $0 }))
                    Button("Tell everyone") { view.foodIsHere() }
                    Button("Cancel", role: .cancel) {}
                } message: {
                    Text(view.live.session?.order?.covered == true
                         ? "Everyone who ordered gets a notification."
                         : view.live.session?.order?.totalCents == nil
                         ? "Everyone who ordered gets a notification. You can add prices from the receipt after, and they’ll see what they owe."
                         : "Everyone who ordered gets a notification with what they owe.")
                }
                .sheet(isPresented: Binding(get: { view.showNamePrompt }, set: { view.showNamePrompt = $0 }),
                       onDismiss: { view.namePromptDismissed() }) {
                    NamePromptView { _ in view.showNamePrompt = false }
                        .presentationDetents([.height(300)])
                        .presentationBackground(Theme.night)
                }
                .sheet(isPresented: Binding(get: { view.showReceipt }, set: { view.showReceipt = $0 })) {
                    if let session = view.live.session {
                        OrderReceiptSheet(session: session, orders: view.orders.orders,
                                          organizerID: session.createdBy, organizerName: view.organizerName(session))
                    }
                }
        }
    }
}

// MARK: - Pieces

/// Taking orders → placed → here, with what's happening now.
private struct StageCard: View {
    let session: GroupSession
    let count: Int
    let now: Date

    var body: some View {
        let stage = session.orderStage
        VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 6) {
                step("Ordering", done: stage != .collecting, current: stage == .collecting)
                bar(filled: stage != .collecting)
                step("Placed", done: stage == .arrived, current: stage == .placed)
                bar(filled: stage == .arrived)
                step("Here", done: stage == .arrived, current: false)
            }
            Text(line)
                .font(Theme.body(15, .semibold))
                .foregroundStyle(Theme.text)
                .fixedSize(horizontal: false, vertical: true)
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .card()
        .accessibilityElement(children: .combine)
    }

    private var line: String {
        switch session.orderStage {
        case .collecting:
            let orders = plural(count, "order") + " in"
            guard let closes = session.closesAt else { return orders }
            if closes <= now { return "\(orders) · orders closed" }
            let minutes = Int(closes.timeIntervalSince(now) / 60)
            return minutes < 60 ? "\(orders) · closes in \(max(minutes, 1)) min" : "\(orders) · closes \(MeetTimes.label(for: closes))"
        case .placed:
            return session.order?.kind == .delivery ? "Ordered · on its way" : "Ordered · getting it soon"
        case .arrived:
            return session.order?.arrivedNote.map { "Food’s here · \($0)" } ?? "Food’s here!"
        }
    }

    private func step(_ title: String, done: Bool, current: Bool) -> some View {
        VStack(spacing: 4) {
            Image(systemName: done ? "checkmark.circle.fill" : current ? "circle.inset.filled" : "circle")
                .font(.system(size: 18, weight: .semibold))
                .foregroundStyle(done || current ? Theme.saffron : Theme.muted.opacity(0.5))
            Text(title).font(Theme.body(11, .semibold)).foregroundStyle(done || current ? Theme.text : Theme.muted)
        }
    }

    private func bar(filled: Bool) -> some View {
        Capsule().fill(filled ? Theme.saffron : Theme.track).frame(height: 3).frame(maxWidth: .infinity).padding(.bottom, 16)
    }
}

/// "You owe Chip $16.76", with Venmo / Cash App buttons and I paid.
private struct OweCard: View {
    let session: GroupSession
    let order: OrderEntry
    let organizer: String
    let onPaid: (Bool) -> Void

    @Environment(\.openURL) private var openURL

    var body: some View {
        let share = order.shareCents ?? 0
        let note = "\(session.orderPlace?.name ?? session.title) (Tablewhere)"
        VStack(alignment: .leading, spacing: 12) {
            SectionLabel(text: order.paid ? "Paid" : "You owe \(organizer)")
            Text(Money.format(share))
                .font(Theme.display(40))
                .foregroundStyle(order.paid ? Theme.muted : Theme.text)
                .strikethrough(order.paid)
            if !order.paid && share > 0 {
                HStack(spacing: 8) {
                    if let handle = session.order?.venmo, let url = PayLinks.venmo(handle: handle, cents: share, note: note) {
                        payButton("Venmo", url: url)
                    }
                    if let handle = session.order?.cashApp, let url = PayLinks.cashApp(handle: handle, cents: share) {
                        payButton("Cash App", url: url)
                    }
                }
            }
            if share > 0 {
                Button { onPaid(!order.paid) } label: {
                    Label(order.paid ? "I paid · undo" : "I paid", systemImage: order.paid ? "checkmark.circle.fill" : "circle")
                        .font(Theme.body(15, .semibold))
                        .foregroundStyle(order.paid ? Theme.open : Theme.accentText)
                        .frame(minHeight: 40)
                }
                .buttonStyle(.pressable)
            } else {
                Text("Nothing to pay back.").font(Theme.body(14)).foregroundStyle(Theme.muted)
            }
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .card()
    }

    private func payButton(_ title: String, url: URL) -> some View {
        Button { openURL(url) } label: {
            Text("Pay with \(title)")
                .font(Theme.body(15, .bold))
                .foregroundStyle(Theme.onSaffron)
                .padding(.horizontal, 16)
                .frame(minHeight: 44)
                .background(Theme.saffron, in: Capsule())
        }
        .buttonStyle(.pressable)
    }
}
