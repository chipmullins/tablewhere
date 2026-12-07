import SwiftUI
import MapKit
import PickerCore

/// Apple's own place card (iOS 18+): real hours, ratings and photos, free.
/// The app can show this data but can't read it, so nothing filters on it.
///
/// Saved places keep only a name and coordinates, so we find the Apple place
/// with one small search by name around that spot, then keep the closest
/// result whose name matches (`PlaceNameMatch`). Results are kept for the
/// session, so reopening a place doesn't search again.
@MainActor
enum ApplePlaceLookup {
    private static var found: [String: MKMapItem] = [:]
    private static var notFound: Set<String> = []

    @available(iOS 18, *)
    static func mapItem(for place: Place) async -> MKMapItem? {
        // Your own places aren't in Apple Maps.
        if place.id.hasPrefix("custom|") { return nil }
        if let item = found[place.id] { return item }
        if notFound.contains(place.id) { return nil }

        let request = MKLocalSearch.Request()
        request.naturalLanguageQuery = place.name
        request.resultTypes = .pointOfInterest
        request.region = MKCoordinateRegion(center: place.coordinate, latitudinalMeters: 800, longitudinalMeters: 800)
        // A failed search (offline, throttled) isn't remembered, so it tries again next time.
        guard let response = try? await MKLocalSearch(request: request).start() else { return nil }

        let here = CLLocation(latitude: place.latitude, longitude: place.longitude)
        let best = response.mapItems
            .compactMap { item -> (item: MKMapItem, meters: Double)? in
                guard item.identifier != nil,
                      let location = item.placemark.location,
                      PlaceNameMatch.same(item.name ?? "", place.name) else { return nil }
                let meters = location.distance(from: here)
                return meters <= PlaceNameMatch.maxMeters ? (item, meters) : nil
            }
            .min { $0.meters < $1.meters }?
            .item

        if let best { found[place.id] = best } else { notFound.insert(place.id) }
        return best
    }
}

extension View {
    /// Presents Apple's place card for `item` on iOS 18+; does nothing on iOS 17.
    func applePlaceCard(_ item: Binding<MKMapItem?>) -> some View {
        modifier(ApplePlaceCardSheet(item: item))
    }
}

private struct ApplePlaceCardSheet: ViewModifier {
    @Binding var item: MKMapItem?

    func body(content: Content) -> some View {
        if #available(iOS 18, *) {
            // displaysMap: the card covers our map, and Apple asks for one when
            // the place isn't already on screen in a map view.
            content.mapItemDetailSheet(item: $item, displaysMap: true)
        } else {
            content
        }
    }
}
