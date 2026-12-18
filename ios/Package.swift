// swift-tools-version: 5.9
// Swift Package-manifest naast ios/Cercis/project.yml (XcodeGen).
//
// Doel: de gedeelde app-code en de XCTests in Xcode als package kunnen
// openen en draaien (⌘U / `swift test` op de Mac), zonder de app-run te
// vervangen. De app-target in project.yml blijft leidend voor ⌘R op de
// iPhone; deze library sluit CercisApp.swift (@main) en Info.plist
// daarom bewust uit.
import PackageDescription

let package = Package(
    name: "CercisKit",
    platforms: [
        .iOS(.v17),
    ],
    products: [
        .library(
            name: "CercisKit",
            targets: ["CercisKit"]
        ),
    ],
    targets: [
        .target(
            name: "CercisKit",
            path: "Cercis/Cercis",
            exclude: [
                "CercisApp.swift",
                "Resources/Info.plist",
                "Resources/Fonts",
            ],
            resources: [
                .process("Resources/Localizable.xcstrings"),
                .process("Resources/Assets.xcassets"),
                .process("Resources/PrivacyInfo.xcprivacy"),
            ],
            linkerSettings: [
                .linkedLibrary("sqlite3"),
            ]
        ),
        .testTarget(
            name: "CercisKitTests",
            dependencies: ["CercisKit"],
            path: "Cercis/CercisTests",
            resources: [
                .process("Fixtures"),
            ]
        ),
    ]
)
