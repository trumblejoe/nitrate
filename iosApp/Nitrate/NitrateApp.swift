import AVFoundation
import BackgroundTasks
import NitrateKit
import SwiftUI
import UserNotifications

/// Hosts the Kotlin app (Compose Multiplatform) full screen.
@main
struct NitrateApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var appDelegate

    init() {
        // Sound plays with the silent switch on, like any video app.
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .moviePlayback)
        // mpv plays what Apple's player can't (styled subtitles, DTS/TrueHD, Hi10P, MKV as it is).
        MpvBridgeKt.useMpv(make: { NitrateMpvPlayer() })
        // "Play on…" lists Chromecasts (Google's Cast SDK), and EPUBs open in Readium.
        CastBridgeKt.useCast(sdk: NitrateCast())
        BookBridgeKt.useBookReader(reader: ReadiumReader())
    }

    var body: some Scene {
        WindowGroup {
            ComposeView().ignoresSafeArea()
        }
    }
}

struct ComposeView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        MainKt.MainViewController()
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}

/// Checks for invites and new episodes in the background (when iOS allows, every 15 minutes at
/// most; new episodes every 3 hours) and taps on their notifications, which open what they're about.
final class AppDelegate: NSObject, UIApplicationDelegate, UNUserNotificationCenterDelegate {
    static let refreshTask = "dev.nitrate.ios.new-episodes"

    func application(_ application: UIApplication, didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil) -> Bool {
        UNUserNotificationCenter.current().delegate = self
        BGTaskScheduler.shared.register(forTaskWithIdentifier: Self.refreshTask, using: nil) { task in
            Self.scheduleRefresh()
            MainKt.checkNewEpisodes { task.setTaskCompleted(success: true) }
        }
        NotificationCenter.default.addObserver(forName: UIApplication.didEnterBackgroundNotification, object: nil, queue: .main) { _ in
            Self.scheduleRefresh()
        }
        return true
    }

    static func scheduleRefresh() {
        let request = BGAppRefreshTaskRequest(identifier: refreshTask)
        request.earliestBeginDate = Date(timeIntervalSinceNow: 15 * 60)
        try? BGTaskScheduler.shared.submit(request)
    }

    func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse, withCompletionHandler completionHandler: @escaping () -> Void) {
        if let item = response.notification.request.content.userInfo["nitrateItem"] as? String {
            MainKt.openItem(itemId: item)
        }
        // A watch party reminder opens that group's party.
        if let group = response.notification.request.content.userInfo["nitrateParty"] as? String {
            MainKt.openItem(itemId: "party:" + group)
        }
        completionHandler()
    }

    func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification, withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void) {
        completionHandler([.banner, .sound])
    }
}
