// EPUB books in Readium's Swift toolkit (project.yml's Readium package: ReadiumShared, ReadiumStreamer,
// ReadiumNavigator; BSD-3, credited in core/OpenSource). Written against Readium 3.11, whose EPUB
// navigator needs no HTTP server.
//
// Opens a fetched EPUB full screen in Readium's EPUB navigator, from this device's last locator
// (JSON) else the server's progression, and reports each settled place back to Kotlin, which saves
// it on the device and on the server (OpenedBook.Epub.save).

import Foundation
import NitrateKit
import ReadiumNavigator
import ReadiumShared
import ReadiumStreamer
import UIKit

final class ReadiumReader: NSObject, NitrateBookReader {
    private let httpClient = DefaultHTTPClient()
    private lazy var assetRetriever = AssetRetriever(httpClient: httpClient)
    private lazy var opener = PublicationOpener(
        parser: DefaultPublicationParser(httpClient: httpClient, assetRetriever: assetRetriever, pdfFactory: DefaultPDFDocumentFactory())
    )

    func open(path: String, title: String, locator: String?, progression: Double, opened: @escaping (String?) -> Void, place: @escaping (String, KotlinDouble) -> Void) {
        Task { @MainActor in
            guard let url = FileURL(path: path, isDirectory: false),
                  case .success(let asset) = await assetRetriever.retrieve(url: url)
            else { return opened("This EPUB cannot be opened.") }
            guard case .success(let publication) = await opener.open(asset: asset, allowUserInteraction: false)
            else { return opened("This EPUB cannot be opened (it may be protected).") }
            var start = locator.flatMap(Self.locator(from:))
            if start == nil, progression > 0 { start = await publication.locate(progression: progression) }
            guard let navigator = try? EPUBNavigatorViewController(
                publication: publication,
                initialLocation: start,
                config: .init(preferences: EPUBPreferences(theme: .dark))
            ) else { return opened("This EPUB cannot be shown.") }
            guard let top = Self.topController() else { return opened("The reader could not be opened.") }
            top.present(ReaderController(navigator: navigator, title: title, place: place), animated: true)
            opened(nil)
        }
    }

    /// A locator saved as JSON text (Readium's own JSON form).
    static func locator(from json: String) -> Locator? {
        guard let data = json.data(using: .utf8),
              let object = try? JSONSerialization.jsonObject(with: data),
              let value = JSONValue(object)
        else { return nil }
        return try? Locator(json: value)
    }

    @MainActor
    private static func topController() -> UIViewController? {
        var c = UIApplication.shared.connectedScenes.compactMap { ($0 as? UIWindowScene)?.keyWindow }.first?.rootViewController
        while let p = c?.presentedViewController { c = p }
        return c
    }
}

/// The navigator full screen with a Done button; saves the place 1.5 s after it settles and on closing.
private final class ReaderController: UINavigationController, EPUBNavigatorDelegate {
    private let navigator: EPUBNavigatorViewController
    private let place: (String, KotlinDouble) -> Void
    private var pending: DispatchWorkItem?
    private var last: Locator?

    init(navigator: EPUBNavigatorViewController, title: String, place: @escaping (String, KotlinDouble) -> Void) {
        self.navigator = navigator
        self.place = place
        super.init(rootViewController: navigator)
        modalPresentationStyle = .fullScreen
        navigator.title = title
        navigator.delegate = self
        navigator.navigationItem.leftBarButtonItem = UIBarButtonItem(systemItem: .done, primaryAction: UIAction { [weak self] _ in self?.close() })
    }

    @available(*, unavailable)
    required init?(coder: NSCoder) { fatalError("not used") }

    func navigator(_ navigator: Navigator, locationDidChange locator: Locator) {
        last = locator
        pending?.cancel()
        let work = DispatchWorkItem { [weak self] in self?.save() }
        pending = work
        DispatchQueue.main.asyncAfter(deadline: .now() + 1.5, execute: work)
    }

    func navigator(_ navigator: Navigator, presentError error: NavigatorError) {}

    private func save() {
        guard let l = last, let json = try? l.jsonString() else { return }
        // -1: Readium doesn't know how far through the book this is yet; Kotlin then keeps the server's.
        place(json, KotlinDouble(value: l.locations.totalProgression ?? -1))
    }

    private func close() {
        pending?.cancel()
        save()
        dismiss(animated: true)
    }
}
