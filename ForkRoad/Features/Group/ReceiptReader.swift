import SwiftUI
import Vision
import VisionKit
import PickerCore

/// Reads a receipt photo into text the parser understands: Vision finds the
/// words, `ReceiptRows` puts each line back together (name … price).
/// Everything happens on the phone; the photo is never uploaded.
enum ReceiptReader {
    static func text(from images: [UIImage]) async -> String {
        var pages: [String] = []
        for image in images {
            if let page = await text(from: image), !page.isEmpty { pages.append(page) }
        }
        return pages.joined(separator: "\n")
    }

    static func text(from image: UIImage) async -> String? {
        guard let cgImage = image.cgImage else { return nil }
        return await withCheckedContinuation { (continuation: CheckedContinuation<String?, Never>) in
            // Vision can both call back with an error and throw: answer once.
            let once = ResumeOnce(continuation)
            let request = VNRecognizeTextRequest { request, error in
                if error != nil { return once.resume(nil) }
                let observations = (request.results as? [VNRecognizedTextObservation]) ?? []
                let pieces = observations.compactMap { observation -> ReceiptPiece? in
                    guard let best = observation.topCandidates(1).first else { return nil }
                    let box = observation.boundingBox  // 0–1, origin at the bottom left
                    return ReceiptPiece(text: best.string, minX: box.minX, minY: 1 - box.maxY, height: box.height)
                }
                once.resume(ReceiptRows.join(pieces))
            }
            request.recognitionLevel = .accurate
            // Receipts are abbreviations ("CHKN BRTO BWL"): "fixing" them hurts matching.
            request.usesLanguageCorrection = false
            let handler = VNImageRequestHandler(cgImage: cgImage, orientation: image.cgOrientation)
            DispatchQueue.global(qos: .userInitiated).async {
                do { try handler.perform([request]) } catch { once.resume(nil) }
            }
        }
    }
}

private final class ResumeOnce: @unchecked Sendable {
    private let lock = NSLock()
    private var continuation: CheckedContinuation<String?, Never>?
    init(_ continuation: CheckedContinuation<String?, Never>) { self.continuation = continuation }
    func resume(_ value: String?) {
        lock.lock()
        let c = continuation
        continuation = nil
        lock.unlock()
        c?.resume(returning: value)
    }
}

private extension UIImage {
    var cgOrientation: CGImagePropertyOrientation {
        switch imageOrientation {
        case .up: return .up
        case .down: return .down
        case .left: return .left
        case .right: return .right
        case .upMirrored: return .upMirrored
        case .downMirrored: return .downMirrored
        case .leftMirrored: return .leftMirrored
        case .rightMirrored: return .rightMirrored
        @unknown default: return .up
        }
    }
}

/// The system document camera (finds the receipt's edges and flattens it).
struct ReceiptScanner: UIViewControllerRepresentable {
    var onScan: ([UIImage]) -> Void
    var onCancel: () -> Void

    static var isAvailable: Bool { VNDocumentCameraViewController.isSupported }

    func makeUIViewController(context: Context) -> VNDocumentCameraViewController {
        let controller = VNDocumentCameraViewController()
        controller.delegate = context.coordinator
        return controller
    }

    func updateUIViewController(_ controller: VNDocumentCameraViewController, context: Context) {}

    func makeCoordinator() -> Coordinator { Coordinator(self) }

    final class Coordinator: NSObject, VNDocumentCameraViewControllerDelegate {
        let parent: ReceiptScanner
        init(_ parent: ReceiptScanner) { self.parent = parent }

        func documentCameraViewController(_ controller: VNDocumentCameraViewController, didFinishWith scan: VNDocumentCameraScan) {
            parent.onScan((0..<scan.pageCount).map { scan.imageOfPage(at: $0) })
        }

        func documentCameraViewControllerDidCancel(_ controller: VNDocumentCameraViewController) {
            parent.onCancel()
        }

        func documentCameraViewController(_ controller: VNDocumentCameraViewController, didFailWithError error: Error) {
            parent.onCancel()
        }
    }
}
