import SwiftUI
import PickerCore

/// The Filters sheet (1.5): Diet, Leave out (No fast food, Local spots only,
/// No coffee & sweets) and Also show (Bars). Opened from the Filters chip at
/// the start of the place picker's chip row, so the screen has one row of
/// chips instead of a cuisine row and a diet row. Every filter that was on
/// the screen is still here; this only moves them.
struct FiltersSheet: View {
    @Binding var diet: DietFilter
    @Binding var noFastFood: Bool
    @Binding var localOnly: Bool
    @Binding var noCoffeeSweets: Bool
    @Binding var includeBars: Bool

    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            Form {
                Section("Diet") {
                    Picker("Diet", selection: $diet) {
                        Text("Any").tag(DietFilter.none)
                        ForEach(DietFilter.specific) { Text($0.label).tag($0) }
                    }
                    .pickerStyle(.segmented)
                    .listRowBackground(Color.clear)
                    .listRowInsets(EdgeInsets())
                }
                Section("Leave out") {
                    Toggle("No fast food", isOn: $noFastFood)
                    Toggle(isOn: $localOnly) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text("Local spots only")
                            Text("No chains, like Olive Garden")
                                .font(Theme.body(12))
                                .foregroundStyle(Theme.muted)
                        }
                    }
                    Toggle(isOn: $noCoffeeSweets) {
                        VStack(alignment: .leading, spacing: 2) {
                            Text("No coffee & sweets")
                            Text("Coffee shops, donuts, ice cream. Your saved places still show.")
                                .font(Theme.body(12))
                                .foregroundStyle(Theme.muted)
                        }
                    }
                }
                .listRowBackground(Theme.surface)
                Section("Also show") {
                    Toggle(isOn: $includeBars) {
                        Label {
                            VStack(alignment: .leading, spacing: 2) {
                                Text("Bars")
                                Text("Hidden until you turn this on. Searching a bar by name always finds it.")
                                    .font(Theme.body(12))
                                    .foregroundStyle(Theme.muted)
                            }
                        } icon: {
                            Image(systemName: "wineglass").foregroundStyle(Theme.accentText)
                        }
                    }
                }
                .listRowBackground(Theme.surface)
            }
            .tint(Theme.saffron)
            .scrollContentBackground(.hidden)
            .background(Theme.night)
            .navigationTitle("Filters")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() }.bold() }
            }
            .sensoryFeedback(Haptic.tick, trigger: [noFastFood, localOnly, noCoffeeSweets, includeBars])
            .sensoryFeedback(Haptic.tick, trigger: diet)
        }
        .presentationDetents([.medium, .large])
        .presentationBackground(Theme.night)
    }

    /// How many filters are on (lights the chip).
    static func count(diet: DietFilter, noFastFood: Bool, localOnly: Bool, noCoffeeSweets: Bool, includeBars: Bool) -> Int {
        (diet == .none ? 0 : 1) + (noFastFood ? 1 : 0) + (localOnly ? 1 : 0) + (noCoffeeSweets ? 1 : 0) + (includeBars ? 1 : 0)
    }
}

/// The "Filters" chip that opens `FiltersSheet`. Lit, with a count, when any
/// filter is on, so nothing that's on is ever out of sight.
struct FiltersSheetChip: View {
    @Binding var diet: DietFilter
    @Binding var noFastFood: Bool
    @Binding var localOnly: Bool
    @Binding var noCoffeeSweets: Bool
    @Binding var includeBars: Bool
    @State private var showSheet = false

    private var count: Int {
        FiltersSheet.count(diet: diet, noFastFood: noFastFood, localOnly: localOnly,
                           noCoffeeSweets: noCoffeeSweets, includeBars: includeBars)
    }

    var body: some View {
        Button { showSheet = true } label: {
            HStack(spacing: 6) {
                Image(systemName: "line.3.horizontal.decrease")
                Text("Filters")
                if count > 0 {
                    Text("\(count)")
                        .font(Theme.body(12, .bold))
                        .frame(minWidth: 18, minHeight: 18)
                        .background(Theme.onSaffron.opacity(0.15), in: Circle())
                }
            }
            .font(Theme.body(14, .semibold))
            .padding(.horizontal, 14)
            .frame(height: 40)
            .foregroundStyle(count > 0 ? Theme.onSaffron : Theme.text)
            .background(count > 0 ? Theme.saffron : Theme.surface, in: Capsule())
            .overlay(Capsule().strokeBorder(count > 0 ? .clear : Theme.hairline))
        }
        .buttonStyle(.pressable)
        .accessibilityLabel("Filters")
        .accessibilityValue(spoken)
        .accessibilityHint("Diet, leave out, and bars")
        .sheet(isPresented: $showSheet) {
            FiltersSheet(diet: $diet, noFastFood: $noFastFood, localOnly: $localOnly,
                         noCoffeeSweets: $noCoffeeSweets, includeBars: $includeBars)
        }
    }

    private var spoken: String {
        var on: [String] = []
        if diet != .none { on.append(diet.label) }
        if noFastFood { on.append("no fast food") }
        if localOnly { on.append("local spots only") }
        if noCoffeeSweets { on.append("no coffee and sweets") }
        if includeBars { on.append("showing bars") }
        return on.isEmpty ? "None on" : on.joined(separator: ", ")
    }
}
