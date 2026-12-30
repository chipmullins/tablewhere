import SwiftUI
import PickerCore

// The potluck's sheets: bring something else, not needed anymore, the
// details (hosts), and who's coming (with co-hosts).

/// "Bring something else": type it or pick a home meal. Warns when someone's
/// already bringing the same thing. A host's addition goes on the list with
/// them bringing it; a guest's is an extra.
struct PotluckExtraSheet: View {
    let board: PotluckBoard
    let recipes: [String]
    let asHost: Bool
    var openPotluck: Bool = false
    /// Extras are on (or you're an organizer): you can bring it yourself.
    var canBring: Bool = true
    /// Guests (1.4): suggest something for the organizers to put on the list.
    var canSuggest: Bool = false
    var onSuggest: (String, String) -> Void = { _, _ in }
    let onAdd: (String) -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var name = ""
    @State private var note = ""
    @State private var suggesting = false
    @FocusState private var focused: Bool

    private var isSuggesting: Bool { canSuggest && (suggesting || !canBring) }
    private var title: String {
        if canSuggest { return "Add to the potluck" }
        return openPotluck ? "What are you bringing?" : "Bring something else"
    }

    private var clean: String { PotluckItem.cleanName(name) }
    private var duplicate: PotluckItem? { board.duplicate(of: clean) }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    if canSuggest && canBring {
                        Picker("Who brings it", selection: $suggesting) {
                            Text("I’ll bring it").tag(false)
                            Text("Suggest it").tag(true)
                        }
                        .pickerStyle(.segmented)
                    }
                    VStack(alignment: .leading, spacing: 8) {
                        SectionLabel(text: isSuggesting ? "What should someone bring?" : "What are you bringing?")
                        TextField(isSuggesting ? "Like “Bag of ice”" : "Like “Deviled eggs”", text: $name)
                            .font(Theme.body(16, .semibold))
                            .focused($focused)
                            .submitLabel(.done)
                            .onSubmit(add)
                            .padding(.horizontal, 16)
                            .frame(minHeight: 54)
                            .background(Theme.surface, in: RoundedRectangle(cornerRadius: 18, style: .continuous))
                            .overlay(RoundedRectangle(cornerRadius: 18, style: .continuous)
                                .strokeBorder(focused ? Theme.saffron : Theme.hairline, lineWidth: focused ? 2 : 1))
                    }

                    if let duplicate {
                        Label {
                            Text(duplicateText(duplicate))
                                .fixedSize(horizontal: false, vertical: true)
                        } icon: {
                            Image(systemName: "exclamationmark.circle")
                        }
                        .font(Theme.body(14, .medium))
                        .foregroundStyle(Theme.accentText)
                        .padding(14)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(Theme.accentSoft, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
                    }

                    if isSuggesting {
                        TextField("Why it’s needed (optional)", text: $note)
                            .font(Theme.body(15))
                            .padding(.horizontal, 16)
                            .frame(minHeight: 50)
                            .background(Theme.surface, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
                            .overlay(RoundedRectangle(cornerRadius: 16, style: .continuous).strokeBorder(Theme.hairline))
                    }

                    if !recipes.isEmpty && !isSuggesting {
                        VStack(alignment: .leading, spacing: 10) {
                            SectionLabel(text: "From your home meals")
                            PotluckChips(items: Array(recipes.prefix(12))) { recipe in
                                Chip(label: recipe, isSelected: clean == PotluckItem.cleanName(recipe)) { name = recipe }
                            }
                        }
                    }

                    Button(action: add) {
                        Text(isSuggesting ? "Send to the organizers"
                             : asHost || openPotluck ? "Add it · I’m bringing it" : "Add as an extra")
                    }
                    .buttonStyle(.sleek(.saffron, height: 56))
                    .disabled(clean.isEmpty)

                    Text(isSuggesting
                         ? "The organizers decide whether it goes on the list. You’ll get a notification either way."
                         : asHost
                         ? "It shows under who’s bringing what. If plans change, it comes off instead of going on the list for someone else."
                         : "Everyone in the potluck sees what you’re bringing. You can change it later.")
                        .font(Theme.body(13))
                        .foregroundStyle(Theme.muted)
                        .frame(maxWidth: .infinity, alignment: .center)
                        .multilineTextAlignment(.center)
                }
                .padding(16)
            }
            .background(Theme.night)
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
            }
            .onAppear { focused = true }
        }
        .presentationDetents([.medium, .large])
        .presentationBackground(Theme.night)
    }

    private func duplicateText(_ item: PotluckItem) -> String {
        if let who = item.claimedBy {
            return "\(who) is already bringing \(item.name). Add it anyway, or pick something else?"
        }
        return "\(item.name) is already on the list. You can claim it instead."
    }

    private func add() {
        guard !clean.isEmpty else { return }
        if isSuggesting { onSuggest(clean, note) } else { onAdd(clean) }
        dismiss()
    }
}

/// Chips that wrap onto new lines.
struct PotluckChips<Content: View>: View {
    let items: [String]
    @ViewBuilder let content: (String) -> Content

    var body: some View {
        PotluckWrapLayout(spacing: 8) {
            ForEach(items, id: \.self) { content($0) }
        }
    }
}

/// A simple wrapping layout (left to right, then a new line).
struct PotluckWrapLayout: Layout {
    var spacing: CGFloat = 8

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.width ?? .infinity
        var x: CGFloat = 0, y: CGFloat = 0, rowHeight: CGFloat = 0, widest: CGFloat = 0
        for view in subviews {
            let size = view.sizeThatFits(.unspecified)
            if x > 0 && x + size.width > width {
                y += rowHeight + spacing
                x = 0
                rowHeight = 0
            }
            x += size.width + spacing
            rowHeight = max(rowHeight, size.height)
            widest = max(widest, x - spacing)
        }
        return CGSize(width: proposal.width ?? widest, height: y + rowHeight)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var x = bounds.minX, y = bounds.minY, rowHeight: CGFloat = 0
        for view in subviews {
            let size = view.sizeThatFits(.unspecified)
            if x > bounds.minX && x + size.width > bounds.maxX {
                y += rowHeight + spacing
                x = bounds.minX
                rowHeight = 0
            }
            view.place(at: CGPoint(x: x, y: y), proposal: ProposedViewSize(size))
            x += size.width + spacing
            rowHeight = max(rowHeight, size.height)
        }
    }
}

/// Hosts: "Not needed anymore", with an optional reason everyone sees.
struct PotluckNotNeededSheet: View {
    let item: PotluckItem
    let onConfirm: (String) -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var reason = ""

    var body: some View {
        NavigationStack {
            VStack(alignment: .leading, spacing: 16) {
                VStack(alignment: .leading, spacing: 4) {
                    Text(item.name)
                        .font(Theme.display(28))
                        .foregroundStyle(Theme.text)
                    Text(item.claimedBy.map { "\($0) is bringing it" } ?? "Nobody’s claimed it")
                        .font(Theme.body(14))
                        .foregroundStyle(Theme.muted)
                }
                VStack(alignment: .leading, spacing: 8) {
                    SectionLabel(text: "Why? Optional, everyone sees it")
                    TextField("Like “Ana’s bringing cornbread”", text: $reason)
                        .font(Theme.body(15, .medium))
                        .padding(.horizontal, 14)
                        .frame(minHeight: 50)
                        .background(Theme.surface, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                        .onChange(of: reason) {
                            if reason.count > PotluckItem.maxReasonLength {
                                reason = String(reason.prefix(PotluckItem.maxReasonLength))
                            }
                        }
                }
                Button {
                    onConfirm(reason)
                    dismiss()
                } label: {
                    Text("Mark not needed")
                }
                .buttonStyle(.sleek(.saffron, height: 54))
                Text(item.claimedBy == nil
                     ? "It moves to “Not needed anymore”. You can undo it."
                     : "It moves to “Not needed anymore”, and \(item.claimedBy ?? "they") gets a heads-up. You can undo it.")
                    .font(Theme.body(13))
                    .foregroundStyle(Theme.muted)
                Spacer(minLength: 0)
            }
            .padding(16)
            .background(Theme.night)
            .navigationTitle("Not needed anymore")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
            }
        }
        .presentationDetents([.medium])
        .presentationBackground(Theme.night)
    }
}

/// Hosts: the date and time, the address, the note, and whether guests can
/// bring extras.
struct PotluckDetailsSheet: View {
    let session: GroupSession
    let onSave: (Date, String, String, Bool) -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var meetTime: Date
    @State private var address: String
    @State private var note: String
    @State private var allowsExtras: Bool

    init(session: GroupSession, onSave: @escaping (Date, String, String, Bool) -> Void) {
        self.session = session
        self.onSave = onSave
        _meetTime = State(initialValue: session.meetTime ?? Date().addingTimeInterval(86_400))
        _address = State(initialValue: session.address ?? "")
        _note = State(initialValue: session.note ?? "")
        _allowsExtras = State(initialValue: session.takesExtras)
    }

    private var canSave: Bool {
        meetTime.timeIntervalSinceNow > 0 && !address.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    DatePicker("Date & time", selection: $meetTime, in: Date()...,
                               displayedComponents: [.date, .hourAndMinute])
                    TextField("Address", text: $address, axis: .vertical)
                        .textContentType(.fullStreetAddress)
                        .lineLimit(1...3)
                } header: {
                    Text("When & where")
                } footer: {
                    Text("Everyone in the potluck gets a heads-up when these change.")
                }
                .listRowBackground(Theme.surface)

                Section {
                    Toggle("Guests can add their own", isOn: $allowsExtras)
                        .tint(Theme.saffron)
                } footer: {
                    Text("Like “I’m bringing deviled eggs”. Extras show up apart from your list.")
                }
                .listRowBackground(Theme.surface)

                Section {
                    TextField("Optional, like “Bring a container for leftovers”", text: $note, axis: .vertical)
                        .lineLimit(1...4)
                        .onChange(of: note) {
                            if note.count > GroupSession.maxNoteLength { note = String(note.prefix(GroupSession.maxNoteLength)) }
                        }
                } header: {
                    Text("Note for the group")
                } footer: {
                    Text("\(note.count)/\(GroupSession.maxNoteLength)")
                }
                .listRowBackground(Theme.surface)
            }
            .scrollContentBackground(.hidden)
            .background(Theme.night)
            .navigationTitle("Edit details")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") {
                        onSave(meetTime, address, note, allowsExtras)
                        dismiss()
                    }
                    .bold()
                    .disabled(!canSave)
                }
            }
        }
        .presentationBackground(Theme.night)
    }
}

/// Who's coming: the hosts, then everyone else with what they're bringing.
/// The creator makes someone a planner (a co-host, up to 3) or takes it back.
struct PotluckPeopleSheet: View {
    let session: GroupSession
    let members: [GroupMember]
    let board: PotluckBoard
    let me: String?
    let isCreator: Bool
    var isHost: Bool = false
    let onSetHost: (String, Bool) -> Void
    var onMerge: (String, String) -> Void = { _, _ in }

    @Environment(\.dismiss) private var dismiss
    @State private var merging: GroupMember?

    private var hosts: [GroupMember] {
        let creator = members.filter { $0.id == session.createdBy }
        let coHosts = session.coHosts.compactMap { id in members.first { $0.id == id } }
        return creator + coHosts
    }

    private var guests: [GroupMember] {
        members.filter { !session.isHost($0.id) }
            .sorted { $0.name.localizedCaseInsensitiveCompare($1.name) == .orderedAscending }
    }

    private var canAddCoHost: Bool { session.coHosts.count < GroupSession.maxCoHosts }

    var body: some View {
        NavigationStack {
            List {
                Section {
                    ForEach(hosts) { member in row(member) }
                } header: {
                    Text(session.coHosts.isEmpty ? "Organizer" : "Organizer & co-organizers · \(session.coHosts.count) of \(GroupSession.maxCoHosts)")
                }
                .listRowBackground(Theme.surface)

                Section {
                    if guests.isEmpty {
                        Text("Nobody else yet. Send the invite from the potluck.")
                            .font(Theme.body(14))
                            .foregroundStyle(Theme.muted)
                    }
                    ForEach(guests) { member in row(member) }
                } header: {
                    Text("Guests · \(guests.count)")
                } footer: {
                    Text(isCreator
                         ? "Make up to \(GroupSession.maxCoHosts) people co-organizers (tap ⋯ next to their name). Co-organizers can add to what’s needed, mark things not needed, change anyone’s dish, and edit the time, address, and note. Only you can end the potluck or choose co-organizers."
                         : "The organizer and co-organizers can change the list and the details.")
                }
                .listRowBackground(Theme.surface)
            }
            .scrollContentBackground(.hidden)
            .background(Theme.night)
            .navigationTitle("Who’s coming")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() }.bold() }
            }
        }
        .presentationBackground(Theme.night)
    }

    private func row(_ member: GroupMember) -> some View {
        let bringing = board.mine(member.id).map(\.name)
        let isCoHost = session.coHosts.contains(member.id)
        let isTheCreator = member.id == session.createdBy
        return HStack(spacing: 12) {
            PersonDot(name: member.name, size: 40)
            VStack(alignment: .leading, spacing: 2) {
                Text(member.id == me ? "\(member.name) (you)" : member.name)
                    .font(Theme.body(16, .semibold))
                    .foregroundStyle(Theme.text)
                Text(bringing.isEmpty ? "Not bringing anything yet" : bringing.joined(separator: ", "))
                    .font(Theme.body(13))
                    .foregroundStyle(Theme.muted)
                    .lineLimit(2)
            }
            Spacer(minLength: 8)
            if isTheCreator {
                badge("Organizer", fill: Theme.saffron, ink: Theme.onSaffron)
            } else if isCoHost {
                badge("Co-organizer", fill: Theme.accentSoft, ink: Theme.accentText)
            }
            if (isCreator || isHost) && !isTheCreator && members.count > 1 {
                Menu {
                    if isCreator {
                        if isCoHost {
                            Button("Remove as co-organizer", systemImage: "star.slash") { onSetHost(member.id, false) }
                        } else {
                            Button("Make co-organizer", systemImage: "star") { onSetHost(member.id, true) }
                                .disabled(!canAddCoHost)
                        }
                    }
                    Button("Same person as…", systemImage: "person.2.circle") { merging = member }
                } label: {
                    Image(systemName: "ellipsis")
                        .font(.system(size: 17, weight: .semibold))
                        .foregroundStyle(Theme.muted)
                        .frame(width: 36, height: 44)
                        .contentShape(Rectangle())
                }
                .accessibilityLabel("Options for \(member.name)")
                // On this person's menu, so the choices open from it.
                .confirmationDialog("\(member.name) is the same person as…",
                                    isPresented: Binding(get: { merging?.id == member.id }, set: { if !$0 { merging = nil } }),
                                    titleVisibility: .visible) {
                    ForEach(members.filter { $0.id != member.id }) { keep in
                        Button(keep.name) { onMerge(member.id, keep.id) }
                    }
                } message: {
                    Text("For someone who joined twice, like on their phone and their laptop. What they’re bringing moves over, and the extra name comes off the list.")
                }
            }
        }
        .padding(.vertical, 4)
    }

    private func badge(_ text: String, fill: Color, ink: Color) -> some View {
        Text(text)
            .font(Theme.body(12, .bold))
            .foregroundStyle(ink)
            .padding(.horizontal, 10)
            .padding(.vertical, 5)
            .background(fill, in: Capsule())
    }
}

/// Wraps a URL for `.sheet(item:)`.
struct LinkBox: Identifiable {
    let url: URL
    var id: String { url.absoluteString }
}

/// "Open on your computer": your personal link, so the laptop is you too
/// (not a second you on the list).
struct PersonalLinkSheet: View {
    let url: URL
    @Environment(\.dismiss) private var dismiss
    @State private var copied = false

    var body: some View {
        NavigationStack {
            VStack(alignment: .leading, spacing: 16) {
                Label {
                    Text("Open this on your laptop and you’re signed in as you. What you claim shows up in both places.")
                        .fixedSize(horizontal: false, vertical: true)
                } icon: {
                    Image(systemName: "laptopcomputer.and.iphone").foregroundStyle(Theme.accentText)
                }
                .font(Theme.body(15))
                .foregroundStyle(Theme.text)

                ShareLink(item: url, subject: Text("My Tablewhere potluck link"),
                          message: Text("Open on my computer")) {
                    Label("Send it to yourself", systemImage: "paperplane.fill")
                }
                .buttonStyle(.sleek(.saffron, height: 54))

                Button {
                    UIPasteboard.general.url = url
                    copied = true
                } label: {
                    Label(copied ? "Copied" : "Copy link", systemImage: copied ? "checkmark" : "doc.on.doc")
                }
                .buttonStyle(.sleek(.plain, height: 50))

                Label("This link is you. Don’t share it with others.", systemImage: "lock.fill")
                    .font(Theme.body(13))
                    .foregroundStyle(Theme.muted)
                Spacer(minLength: 0)
            }
            .padding(16)
            .background(Theme.night)
            .navigationTitle("Open on your computer")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() }.bold() }
            }
        }
        .presentationDetents([.medium])
        .presentationBackground(Theme.night)
    }
}
