// swift-tools-version:5.9
import PackageDescription

let package = Package(
    name: "MonochromeCore",
    platforms: [.iOS(.v17)],
    products: [.library(name: "MonochromeCore", targets: ["MonochromeCore"])],
    targets: [
        .binaryTarget(name: "MonoCoreFFI", path: "MonoCoreFFI.xcframework"),
        .target(name: "MonochromeCore", dependencies: ["MonoCoreFFI"], path: "Sources/MonochromeCore"),
    ]
)
