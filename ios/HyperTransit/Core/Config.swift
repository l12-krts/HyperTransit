import Foundation

/// Build-time values injected through xcconfig → Info.plist (never hard-coded).
enum Config {
    private static func string(_ key: String) -> String {
        (Bundle.main.object(forInfoDictionaryKey: key) as? String)?
            .trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
    }

    static var backendURL: URL {
        #if DEBUG
        // CI screenshots point the app at a backend running on the runner (-HTBackendURL launch argument).
        if let override = UserDefaults.standard.string(forKey: "HTBackendURL"), let url = URL(string: override) {
            return url
        }
        #endif
        // Strip stray escaping that a build script may leave behind (e.g. "https:\/\/host").
        let raw = string("HTBackendURL").replacingOccurrences(of: "\\", with: "")
        return URL(string: raw) ?? URL(string: "http://localhost:3000")!
    }

    static var googleClientID: String { string("HTGoogleClientID") }

    /// `com.googleusercontent.apps.<id>` — the OAuth redirect scheme for iOS clients.
    static var googleRedirectScheme: String { string("HTGoogleRedirectScheme") }

    static var mapboxConfigured: Bool { !string("MBXAccessToken").isEmpty }

    /// Athens bounding box used to keep the camera and searches local.
    static let athensCenter = (lat: 37.9838, lon: 23.7275)
}
