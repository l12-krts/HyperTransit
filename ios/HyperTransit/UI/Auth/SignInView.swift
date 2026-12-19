import SwiftUI

/// First launch: the whole app is locked to whitelisted Google accounts.
struct SignInView: View {
    @Environment(AppModel.self) private var model
    @State private var busy = false
    @State private var appeared = false

    var body: some View {
        ZStack {
            // Soft animated line-color field behind the glass.
            MeshGradient(
                width: 3, height: 3,
                points: [[0, 0], [0.5, 0], [1, 0], [0, 0.5], [appeared ? 0.6 : 0.4, 0.5], [1, 0.5], [0, 1], [0.5, 1], [1, 1]],
                colors: [
                    Color(hex: "#00a651"), Color(hex: "#ffd200"), Color(hex: "#007ac9"),
                    Color(hex: "#ef3e33"), .white, Color(hex: "#6ab023"),
                    Color(hex: "#153ce0"), Color(hex: "#8e44ad"), Color(hex: "#f19a1e"),
                ]
            )
            .opacity(0.55)
            .blur(radius: 40)
            .ignoresSafeArea()
            .animation(.easeInOut(duration: 6).repeatForever(autoreverses: true), value: appeared)

            VStack(spacing: 28) {
                Spacer()
                Wordmark(size: 44)
                    .scaleEffect(appeared ? 1 : 0.96)
                    .opacity(appeared ? 1 : 0)
                Text("Athens, live.")
                    .font(.title3)
                    .foregroundStyle(.secondary)
                Spacer()

                VStack(spacing: 12) {
                    Button {
                        busy = true
                        Task {
                            await model.signIn()
                            busy = false
                        }
                    } label: {
                        HStack(spacing: 10) {
                            if busy { ProgressView() } else { Image(systemName: "person.crop.circle.badge.checkmark") }
                            Text("Continue with Google").font(.headline)
                        }
                        .frame(maxWidth: .infinity, minHeight: 52)
                    }
                    .buttonStyle(.glassProminent)
                    .disabled(busy)

                    if let error = model.authError {
                        Text(error)
                            .font(.footnote)
                            .foregroundStyle(.red)
                            .multilineTextAlignment(.center)
                            .transition(.opacity)
                    }
                    HStack(spacing: 4) {
                        Text("Invite only")
                        InfoTip(text: "Ask the admin to add your email")
                    }
                    .font(.footnote)
                    .foregroundStyle(.secondary)
                }
                .padding(.horizontal, 28)
                .padding(.bottom, 24)
            }
        }
        .onAppear {
            withAnimation(.smooth(duration: 0.8)) { appeared = true }
        }
        .animation(.smooth, value: model.authError)
    }
}
