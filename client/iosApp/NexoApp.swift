import SwiftUI
import NexoShared

@main
struct NexoApp: App {
    var body: some Scene {
        WindowGroup {
            ChatView()
                .ignoresSafeArea()
                .preferredColorScheme(.dark)
        }
    }
}

private struct ChatView: UIViewControllerRepresentable {
    func makeUIViewController(context: Context) -> UIViewController {
        MainViewControllerKt.MainViewController()
    }

    func updateUIViewController(_ controller: UIViewController, context: Context) {}
}
