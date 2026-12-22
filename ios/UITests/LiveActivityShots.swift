import XCTest

/// Opens each Live Activity for real and photographs it small, expanded and on the Lock Screen.
/// Run by the "iOS screenshots" workflow, which passes DEMO_TOKEN and SHOTS_DIR.
final class LiveActivityShots: XCTestCase {
    private let board = XCUIApplication(bundleIdentifier: "com.apple.springboard")

    @MainActor
    func testLiveActivities() throws {
        let env = ProcessInfo.processInfo.environment
        let token = try XCTUnwrap(env["DEMO_TOKEN"])
        let names = (env["LIVE"] ?? "walk wait ride track tracktall").split(separator: " ").map(String.init)
        for name in names {
            let app = XCUIApplication()
            app.launchArguments = ["-HTBackendURL", "http://127.0.0.1:3000", "-HTDemoToken", token, "-HTScreen", "live:\(name)"]
            app.launch()
            sleep(28)
            XCUIDevice.shared.press(.home)
            sleep(3)
            try shoot("\(name)-1small")
            board.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.035)).press(forDuration: 1.2)
            sleep(2)
            try shoot("\(name)-2large")
            XCUIDevice.shared.press(.home)
            sleep(1)
            XCUIDevice.shared.perform(NSSelectorFromString("pressLockButton"))
            sleep(2)
            XCUIDevice.shared.press(.home)
            sleep(2)
            try shoot("\(name)-3lock")
            // No passcode: a swipe unlocks.
            board.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.99))
                .press(forDuration: 0.05, thenDragTo: board.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.3)))
            sleep(1)
            app.terminate()
        }
    }

    @MainActor
    private func shoot(_ name: String) throws {
        let dir = try XCTUnwrap(ProcessInfo.processInfo.environment["SHOTS_DIR"])
        try XCUIScreen.main.screenshot().pngRepresentation.write(to: URL(fileURLWithPath: dir).appending(path: "live-\(name).png"))
    }
}
