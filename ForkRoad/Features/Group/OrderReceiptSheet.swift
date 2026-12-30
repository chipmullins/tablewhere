import SwiftUI
import PhotosUI
import PickerCore

/// The organizer's receipt: scan it (or pick a screenshot, or paste an order
/// email), check what was read, match each line to whoever ordered it, and
/// send everyone their share. Lines are matched to orders automatically; the
/// organizer fixes anything that's off. Nothing is sent until every line is
/// someone's and the numbers add up.
struct OrderReceiptSheet: View {
    let session: GroupSession
    let orders: [OrderEntry]
    let organizerID: String
    let organizerName: String

    @Environment(\.dismiss) private var dismiss

    private enum Phase { case choose, reading, review }
    @State private var phase: Phase = .choose
    @State private var receipt = Receipt()
    @State private var owners: [String?] = []
    @State private var splitEvenly = false
    @State private var showScanner = false
    @State private var photo: PhotosPickerItem?
    @State private var showPaste = false
    @State private var pasted = ""
    @State private var editing: Target?
    @State private var editText = ""
    @State private var editName = ""
    @State private var isSending = false
    @State private var errorMessage: String?
    @State private var sendTaps = 0

    private enum Target: Hashable { case line(Int), newLine, tax, fees, tip, discount, total }

    private struct Person: Identifiable {
        let id: String
        let name: String
    }

    /// Everyone with an order, then you (your food is just yours if you didn't add an order).
    private var people: [Person] {
        var list = orders.map { Person(id: $0.userID, name: $0.userID == organizerID ? "\($0.name) (you)" : $0.name) }
        if !list.contains(where: { $0.id == organizerID }) { list.append(Person(id: organizerID, name: "\(organizerName) (you)")) }
        return list
    }

    private func name(of owner: String?) -> String {
        guard let owner else { return "Not matched" }
        if owner == BillSplit.everyone { return "Everyone" }
        return people.first { $0.id == owner }?.name ?? "Someone"
    }

    private var unmatched: Int { owners.filter { $0 == nil }.count }

    private var shares: [String: Int] {
        let items = BillSplit.itemCents(lines: receipt.lines, owners: owners, people: people.map(\.id))
        return BillSplit.shares(itemCents: items, extras: receipt.extras, evenly: splitEvenly)
    }

    var body: some View {
        NavigationStack {
            Group {
                switch phase {
                case .choose: chooser
                case .reading:
                    VStack(spacing: 14) {
                        ProgressView().tint(Theme.saffron)
                        Text("Reading the receipt…").font(Theme.body(15)).foregroundStyle(Theme.muted)
                    }
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                case .review: review
                }
            }
            .background(Theme.night)
            .navigationTitle("Receipt")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                if phase == .review {
                    ToolbarItem(placement: .topBarTrailing) {
                        Button("Start over") { phase = .choose }
                    }
                }
            }
            .safeAreaInset(edge: .bottom) { if phase == .review { sendBar } }
        }
        .presentationBackground(Theme.night)
        .interactiveDismissDisabled(phase == .review)
        .onAppear(perform: reopenSent)
        .fullScreenCover(isPresented: $showScanner) {
            ReceiptScanner(onScan: { images in
                showScanner = false
                read { await ReceiptReader.text(from: images) }
            }, onCancel: { showScanner = false })
            .ignoresSafeArea()
        }
        .onChange(of: photo) {
            guard let photo else { return }
            self.photo = nil
            read {
                guard let data = try? await photo.loadTransferable(type: Data.self), let image = UIImage(data: data) else { return "" }
                return await ReceiptReader.text(from: [image])
            }
        }
        .sheet(isPresented: $showPaste) { pasteSheet }
        .alert(editTitle, isPresented: Binding(get: { editing != nil }, set: { if !$0 { editing = nil } })) {
            if editing == .newLine || isLine(editing) {
                TextField("Item", text: $editName)
            }
            TextField("0.00", text: $editText).keyboardType(.decimalPad)
            Button("Save") { saveEdit() }
            if isLine(editing) { Button("Remove line", role: .destructive) { removeEditedLine() } }
            Button("Cancel", role: .cancel) {}
        }
        .alert("Couldn’t send", isPresented: Binding(get: { errorMessage != nil }, set: { if !$0 { errorMessage = nil } })) {
            Button("OK", role: .cancel) {}
        } message: { Text(errorMessage ?? "") }
        .sensoryFeedback(Haptic.commit, trigger: sendTaps)
    }

    // MARK: Choose

    private var chooser: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                Text("Scan it and Tablewhere matches each item to whoever ordered it. You check it before anything’s sent.")
                    .font(Theme.body(15))
                    .foregroundStyle(Theme.muted)
                    .padding(.bottom, 4)
                if ReceiptScanner.isAvailable {
                    sourceButton("Scan the receipt", "camera.viewfinder", "Paper receipt or a screen") { showScanner = true }
                }
                PhotosPicker(selection: $photo, matching: .images) {
                    sourceRow("Choose a screenshot", "photo.on.rectangle", "From DoorDash, Uber Eats or the restaurant’s app")
                }
                .buttonStyle(.pressable)
                sourceButton("Paste the order email", "doc.on.clipboard", "Copy the items and totals, then paste") {
                    pasted = UIPasteboard.general.hasStrings ? (UIPasteboard.general.string ?? "") : ""
                    showPaste = true
                }
                sourceButton("Type it in", "keyboard", "Start blank and add each line") {
                    start(with: Receipt())
                }
            }
            .padding(16)
        }
    }

    private func sourceButton(_ title: String, _ icon: String, _ detail: String, action: @escaping () -> Void) -> some View {
        Button(action: action) { sourceRow(title, icon, detail) }.buttonStyle(.pressable)
    }

    private func sourceRow(_ title: String, _ icon: String, _ detail: String) -> some View {
        HStack(spacing: 14) {
            Image(systemName: icon)
                .font(.system(size: 18, weight: .semibold))
                .foregroundStyle(Theme.accentText)
                .frame(width: 44, height: 44)
                .background(Theme.accentSoft, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
            VStack(alignment: .leading, spacing: 2) {
                Text(title).font(Theme.body(16, .semibold)).foregroundStyle(Theme.text)
                Text(detail).font(Theme.body(13)).foregroundStyle(Theme.muted)
            }
            Spacer(minLength: 0)
            Image(systemName: "chevron.right").foregroundStyle(Theme.muted)
        }
        .padding(14)
        .card()
    }

    private var pasteSheet: some View {
        NavigationStack {
            TextEditor(text: $pasted)
                .font(Theme.body(15))
                .scrollContentBackground(.hidden)
                .padding(12)
                .background(Theme.surface)
                .navigationTitle("Paste the receipt")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) { Button("Cancel") { showPaste = false } }
                    ToolbarItem(placement: .confirmationAction) {
                        Button("Read it") {
                            showPaste = false
                            let text = pasted
                            read { text }
                        }
                        .disabled(pasted.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                    }
                }
        }
        .presentationDetents([.medium, .large])
    }

    private func read(_ text: @escaping () async -> String) {
        phase = .reading
        Task {
            let raw = await text()
            start(with: ReceiptParser.parse(raw))
        }
    }

    /// Already sent: open it as it was (everyone's lines, the shared ones, the
    /// amounts at the bottom), to fix a price or who had what. "Start over" rescans.
    private func reopenSent() {
        guard phase == .choose, session.order?.totalCents != nil, let saved = session.order?.receipt else { return }
        let (rebuilt, rebuiltOwners) = saved.rebuilt(orders: orders.map { (id: $0.userID, lines: $0.lines) })
        guard !rebuilt.lines.isEmpty else { return }
        receipt = rebuilt
        owners = rebuiltOwners
        splitEvenly = session.order?.splitEvenly ?? false
        phase = .review
    }

    private func start(with parsed: Receipt) {
        receipt = parsed
        owners = ReceiptMatcher.match(parsed.lines, orders: orders.map { (id: $0.userID, text: $0.text) })
        phase = .review
    }

    // MARK: Review

    private var review: some View {
        List {
            if receipt.lines.isEmpty {
                Section {
                    Text("Couldn’t find any items. Add them below, or start over with a clearer photo.")
                        .font(Theme.body(14)).foregroundStyle(Theme.muted)
                }
            }
            if !receipt.addsUp, let total = receipt.total {
                Section {
                    Label("These add up to \(Money.format(receipt.expectedTotal)), but the receipt says \(Money.format(total)). Tap a price to fix it.",
                          systemImage: "exclamationmark.triangle.fill")
                        .font(Theme.body(14))
                        .foregroundStyle(Theme.danger)
                }
            }
            Section {
                ForEach(Array(receipt.lines.enumerated()), id: \.offset) { index, line in
                    lineRow(index, line)
                }
                .onDelete { offsets in
                    for index in offsets.sorted(by: >) where index < receipt.lines.count {
                        receipt.lines.remove(at: index)
                        owners.remove(at: index)
                    }
                }
                Button { editName = ""; editText = ""; editing = .newLine } label: {
                    Label("Add a line", systemImage: "plus.circle.fill").foregroundStyle(Theme.accentText)
                }
            } header: {
                Text("Items")
            } footer: {
                Text(unmatched == 0 ? "Every item is matched. Tap a name to change it."
                     : "\(plural(unmatched, "item")) not matched yet. Tap “Who?” to choose.")
            }
            Section {
                amountRow("Tax", receipt.tax, .tax)
                amountRow("Fees", receipt.fees, .fees)
                amountRow("Tip", receipt.tip, .tip)
                amountRow("Discount", -receipt.discount, .discount)
                HStack {
                    Text("Total").font(Theme.body(15, .bold))
                    Spacer()
                    Button(Money.format(receipt.total ?? receipt.expectedTotal)) {
                        editText = String(format: "%.2f", Double(receipt.total ?? receipt.expectedTotal) / 100)
                        editing = .total
                    }
                    .font(Theme.body(15, .bold))
                }
                Picker("Split tax, fees & tip", selection: $splitEvenly) {
                    Text("By order size").tag(false)
                    Text("Evenly").tag(true)
                }
            } header: {
                Text("Extras")
            }
            Section {
                ForEach(people) { person in
                    HStack {
                        Text(person.name)
                        Spacer()
                        Text(Money.format(shares[person.id] ?? 0)).font(Theme.body(15, .semibold))
                    }
                }
            } header: {
                Text("Everyone’s share")
            } footer: {
                if !orders.contains(where: { $0.userID == organizerID }) {
                    Text("Your share is yours. It isn’t sent to anyone.")
                }
            }
        }
        .scrollContentBackground(.hidden)
    }

    private func lineRow(_ index: Int, _ line: ReceiptLine) -> some View {
        HStack(spacing: 10) {
            VStack(alignment: .leading, spacing: 2) {
                Text((line.isModifier ? "+ " : "") + (line.quantity > 1 ? "\(line.quantity)× " : "") + line.text)
                    .font(Theme.body(15))
                    .foregroundStyle(line.isModifier ? Theme.muted : Theme.text)
                    .padding(.leading, line.isModifier ? 14 : 0)
                Button(Money.format(line.cents)) {
                    editName = line.text
                    editText = String(format: "%.2f", Double(line.cents) / 100)
                    editing = .line(index)
                }
                .font(Theme.body(13))
                .foregroundStyle(Theme.muted)
                .buttonStyle(.borderless)
                .padding(.leading, line.isModifier ? 14 : 0)
            }
            Spacer(minLength: 8)
            Menu {
                ForEach(people) { person in
                    Button(person.name) { assign(index, to: person.id) }
                }
                Button("Split with everyone") { assign(index, to: BillSplit.everyone) }
            } label: {
                Text(owners.indices.contains(index) && owners[index] != nil ? name(of: owners[index]) : "Who?")
                    .font(Theme.body(14, .semibold))
                    .foregroundStyle(owners.indices.contains(index) && owners[index] != nil ? Theme.text : Theme.onSaffron)
                    .lineLimit(1)
                    .padding(.horizontal, 12)
                    .frame(minHeight: 34)
                    .background(owners.indices.contains(index) && owners[index] != nil ? Theme.surfaceHigh : Theme.saffron,
                                in: Capsule())
            }
            .accessibilityLabel("Who had \(line.text)? \(name(of: owners.indices.contains(index) ? owners[index] : nil))")
        }
    }

    private func amountRow(_ title: String, _ cents: Int, _ target: Target) -> some View {
        HStack {
            Text(title)
            Spacer()
            Button(Money.format(cents)) {
                editText = String(format: "%.2f", Double(abs(cents)) / 100)
                editing = target
            }
        }
    }

    /// An item and the add-ons right under it go to the same person.
    private func assign(_ index: Int, to owner: String) {
        guard owners.indices.contains(index) else { return }
        owners[index] = owner
        var next = index + 1
        while next < receipt.lines.count, receipt.lines[next].isModifier {
            owners[next] = owner
            next += 1
        }
    }

    private func isLine(_ target: Target?) -> Bool {
        if case .line = target { return true }
        return false
    }

    private var editTitle: String {
        switch editing {
        case .line: return "Change this line"
        case .newLine: return "Add a line"
        case .tax: return "Tax"
        case .fees: return "Fees"
        case .tip: return "Tip"
        case .discount: return "Discount"
        case .total: return "Receipt total"
        case nil: return ""
        }
    }

    private func saveEdit() {
        guard let target = editing, let cents = Money.parse(editText) else { return }
        let amount = abs(cents)
        switch target {
        case .line(let index):
            guard receipt.lines.indices.contains(index) else { return }
            receipt.lines[index].cents = cents
            let name = editName.trimmingCharacters(in: .whitespacesAndNewlines)
            if !name.isEmpty { receipt.lines[index].text = String(name.prefix(80)) }
        case .newLine:
            let name = editName.trimmingCharacters(in: .whitespacesAndNewlines)
            receipt.lines.append(ReceiptLine(text: name.isEmpty ? "Item" : String(name.prefix(80)), cents: cents))
            owners.append(nil)
        case .tax: receipt.tax = amount
        case .fees: receipt.fees = amount
        case .tip: receipt.tip = amount
        case .discount: receipt.discount = amount
        case .total: receipt.total = amount
        }
        editing = nil
    }

    private func removeEditedLine() {
        guard case .line(let index) = editing, receipt.lines.indices.contains(index) else { return }
        receipt.lines.remove(at: index)
        owners.remove(at: index)
        editing = nil
    }

    // MARK: Send

    private var problem: String? {
        if receipt.lines.isEmpty { return "Add the items first" }
        if unmatched > 0 { return unmatched == 1 ? "1 item still needs a person" : "\(unmatched) items still need a person" }
        if !receipt.addsUp { return "The items don’t add up to the total" }
        if receipt.expectedTotal < 0 { return "The total can’t be below zero" }
        return nil
    }

    private var sendBar: some View {
        VStack(spacing: 8) {
            Text(problem ?? "\(Money.format(receipt.expectedTotal)) · \(plural(orders.filter { $0.userID != organizerID }.count, "person", "people")) will see their share")
                .font(Theme.body(13, .semibold))
                .foregroundStyle(problem == nil ? Theme.muted : Theme.danger)
                .lineLimit(1)
            Button(action: send) {
                HStack(spacing: 8) {
                    if isSending { ProgressView().tint(Theme.onSaffron) }
                    Text(session.order?.totalCents == nil ? "Send everyone their share" : "Send the new totals")
                }
                .font(Theme.display(17))
                .foregroundStyle(problem == nil ? Theme.onSaffron : Theme.muted)
                .frame(maxWidth: .infinity, minHeight: 54)
                .background(problem == nil ? Theme.saffron : Theme.surfaceHigh,
                            in: RoundedRectangle(cornerRadius: 18, style: .continuous))
            }
            .buttonStyle(.pressable)
            .disabled(problem != nil || isSending)
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 10)
        .background(Theme.night)
    }

    private func send() {
        isSending = true
        Task {
            defer { isSending = false }
            do {
                try await GroupService.shared.sendTotals(
                    sessionID: session.id, receipt: receipt, owners: owners, splitEvenly: splitEvenly,
                    people: people.map(\.id), withOrders: Set(orders.map(\.userID)))
                sendTaps += 1
                dismiss()
            } catch {
                errorMessage = GroupService.message(for: error)
            }
        }
    }
}
