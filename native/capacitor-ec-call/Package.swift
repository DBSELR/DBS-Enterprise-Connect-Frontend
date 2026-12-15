// swift-tools-version: 5.9
import PackageDescription

let package = Package(
    name: "CapacitorEcCall",
    platforms: [.iOS(.v16)],
    products: [
        .library(name: "CapacitorEcCall", targets: ["EcCallPlugin"])
    ],
    dependencies: [
        .package(name: "capacitor-ios", path: "../../apps/mobile/ios/App/CapApp-SPM/symlinks/capacitor-ios"),
        .package(url: "https://github.com/livekit/client-sdk-swift.git", from: "2.6.0")
    ],
    targets: [
        .target(
            name: "EcCallPlugin",
            dependencies: [
                .product(name: "Capacitor", package: "capacitor-ios"),
                .product(name: "Cordova", package: "capacitor-ios"),
                .product(name: "LiveKit", package: "client-sdk-swift")
            ],
            path: "ios/Sources/EcCallPlugin"
        )
    ]
)
