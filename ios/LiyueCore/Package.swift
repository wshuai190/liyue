// swift-tools-version:5.9
import PackageDescription

// Everything that is not a screen: search, ranking, song identification, lyrics, audio retrieval.
// It also builds on macOS, so the logic can be tested without a device.
let package = Package(
    name: "LiyueCore",
    platforms: [.iOS(.v16), .macOS(.v13)],
    products: [.library(name: "LiyueCore", targets: ["LiyueCore"])],
    dependencies: [
        // Pinned: this code talks to YouTube on the device. Only its local mode is used.
        .package(url: "https://github.com/alexeichhorn/YouTubeKit.git", revision: "7618e15c0fe10c8b0aff86b7241cd90cbe447f35"),
    ],
    targets: [
        .target(name: "LiyueCore", dependencies: ["YouTubeKit", "EqualizerTap"]),
        .target(name: "EqualizerTap", linkerSettings: [.linkedFramework("MediaToolbox")]),
        .testTarget(name: "LiyueCoreTests", dependencies: ["LiyueCore"]),
    ]
)
