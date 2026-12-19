import AuthenticationServices
import CryptoKit
import Foundation
import UIKit

/// Google OAuth 2.0 for native apps (authorization code + PKCE, no client secret),
/// then exchanges the ID token for a HyperTransit session that the backend checks
/// against the email whitelist. No Google SDK needed.
@MainActor
final class AuthService: NSObject, ASWebAuthenticationPresentationContextProviding {
    enum AuthError: LocalizedError {
        case notConfigured, cancelled, badCallback, noIdToken
        var errorDescription: String? {
            switch self {
            case .notConfigured: String(localized: "Google sign-in isn't configured")
            case .cancelled: nil
            case .badCallback: String(localized: "Sign-in failed")
            case .noIdToken: String(localized: "Google didn't return an identity")
            }
        }
    }

    private var session: ASWebAuthenticationSession?

    func signInWithGoogle() async throws -> AuthResponse {
        let clientID = Config.googleClientID
        let scheme = Config.googleRedirectScheme
        guard !clientID.isEmpty, scheme.hasPrefix("com.googleusercontent.apps."), !scheme.hasSuffix(".unset") else {
            throw AuthError.notConfigured
        }
        let redirect = "\(scheme):/oauth2redirect"
        let verifier = Self.randomURLSafe(64)
        let challenge = Data(SHA256.hash(data: Data(verifier.utf8))).base64URL
        let state = Self.randomURLSafe(24)

        var auth = URLComponents(string: "https://accounts.google.com/o/oauth2/v2/auth")!
        auth.queryItems = [
            .init(name: "client_id", value: clientID),
            .init(name: "redirect_uri", value: redirect),
            .init(name: "response_type", value: "code"),
            .init(name: "scope", value: "openid email profile"),
            .init(name: "code_challenge", value: challenge),
            .init(name: "code_challenge_method", value: "S256"),
            .init(name: "state", value: state),
            .init(name: "prompt", value: "select_account"),
        ]

        let callback: URL = try await withCheckedThrowingContinuation { cont in
            let s = ASWebAuthenticationSession(url: auth.url!, callback: .customScheme(scheme)) { url, error in
                if let url { cont.resume(returning: url) }
                else if let e = error as? ASWebAuthenticationSessionError, e.code == .canceledLogin { cont.resume(throwing: AuthError.cancelled) }
                else { cont.resume(throwing: error ?? AuthError.badCallback) }
            }
            s.presentationContextProvider = self
            s.prefersEphemeralWebBrowserSession = false
            session = s
            s.start()
        }

        let items = URLComponents(url: callback, resolvingAgainstBaseURL: false)?.queryItems ?? []
        guard items.first(where: { $0.name == "state" })?.value == state,
              let code = items.first(where: { $0.name == "code" })?.value
        else { throw AuthError.badCallback }

        var token = URLRequest(url: URL(string: "https://oauth2.googleapis.com/token")!)
        token.httpMethod = "POST"
        token.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "content-type")
        let form: [String: String] = [
            "code": code,
            "client_id": clientID,
            "redirect_uri": redirect,
            "code_verifier": verifier,
            "grant_type": "authorization_code",
        ]
        token.httpBody = form
            .map { "\($0.key)=\($0.value.addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? "")" }
            .joined(separator: "&")
            .data(using: .utf8)
        let (data, _) = try await URLSession.shared.data(for: token)
        struct TokenResponse: Decodable { let id_token: String? }
        guard let idToken = try JSONDecoder().decode(TokenResponse.self, from: data).id_token else {
            throw AuthError.noIdToken
        }
        return try await APIClient.shared.signIn(idToken: idToken)
    }

    nonisolated func presentationAnchor(for session: ASWebAuthenticationSession) -> ASPresentationAnchor {
        MainActor.assumeIsolated {
            UIApplication.shared.connectedScenes
                .compactMap { ($0 as? UIWindowScene)?.keyWindow }
                .first ?? ASPresentationAnchor()
        }
    }

    private static func randomURLSafe(_ bytes: Int) -> String {
        var b = [UInt8](repeating: 0, count: bytes)
        _ = SecRandomCopyBytes(kSecRandomDefault, bytes, &b)
        return Data(b).base64URL
    }
}

private extension Data {
    var base64URL: String {
        base64EncodedString().replacingOccurrences(of: "+", with: "-").replacingOccurrences(of: "/", with: "_").replacingOccurrences(of: "=", with: "")
    }
}
