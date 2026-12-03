// swift-tools-version: 6.2

import PackageDescription

let mainActorByDefault: [SwiftSetting] = [.defaultIsolation(MainActor.self)]

let coreProducts: [Target.Dependency] = [
    .product(name: "WrModels", package: "Core"),
    .product(name: "WrNetwork", package: "Core"),
    .product(name: "WrStorage", package: "Core"),
    .product(name: "WrData", package: "Core"),
    .product(name: "WrSession", package: "Core"),
    .product(name: "WrDesign", package: "Core"),
    .product(name: "WrAnalytics", package: "Core"),
]

let package = Package(
    name: "Features",
    defaultLocalization: "en",
    platforms: [.iOS(.v17), .macOS(.v26)],
    products: [
        .library(name: "AuthFeature", targets: ["AuthFeature"]),
        .library(name: "SetupFeature", targets: ["SetupFeature"]),
        .library(name: "DocumentsFeature", targets: ["DocumentsFeature"]),
        .library(name: "SearchFeature", targets: ["SearchFeature"]),
        .library(name: "SettingsFeature", targets: ["SettingsFeature"]),
        .library(name: "ClaudeCodeFeature", targets: ["ClaudeCodeFeature"]),
    ],
    dependencies: [
        .package(path: "../Core"),
        .package(path: "../Editor"),
    ],
    targets: [
        .target(name: "SetupFeature", dependencies: coreProducts, swiftSettings: mainActorByDefault),
        .target(name: "AuthFeature", dependencies: coreProducts + ["SetupFeature"], swiftSettings: mainActorByDefault),
        .target(
            name: "DocumentsFeature",
            dependencies: coreProducts + [
                .product(name: "NoteEditor", package: "Editor"),
                .product(name: "Writeopia", package: "Editor"),
            ],
            swiftSettings: mainActorByDefault
        ),
        .target(
            name: "SearchFeature",
            dependencies: coreProducts + ["DocumentsFeature", .product(name: "NoteEditor", package: "Editor")],
            swiftSettings: mainActorByDefault
        ),
        .target(
            name: "ClaudeCodeFeature",
            dependencies: coreProducts + [
                .product(name: "Writeopia", package: "Editor"),
                .product(name: "WriteopiaUI", package: "Editor"),
            ],
            swiftSettings: mainActorByDefault
        ),
        .target(
            name: "SettingsFeature",
            dependencies: coreProducts + [
                "SetupFeature",
                // The Claude Code switch, in the AI settings of the Mac.
                "ClaudeCodeFeature",
                // The header pictures, drawn like in the editor.
                .product(name: "WriteopiaUI", package: "Editor"),
            ],
            swiftSettings: mainActorByDefault
        ),
        .testTarget(
            name: "DocumentsFeatureTests",
            dependencies: ["DocumentsFeature"] + coreProducts,
            swiftSettings: mainActorByDefault
        ),
        .testTarget(
            name: "SettingsFeatureTests",
            dependencies: ["SettingsFeature"] + coreProducts,
            swiftSettings: mainActorByDefault
        ),
        .testTarget(
            name: "ClaudeCodeFeatureTests",
            dependencies: ["ClaudeCodeFeature"] + coreProducts + [
                .product(name: "Writeopia", package: "Editor"),
                .product(name: "WriteopiaUI", package: "Editor"),
            ],
            swiftSettings: mainActorByDefault
        ),
        .testTarget(
            name: "AuthFeatureTests",
            dependencies: ["AuthFeature"] + coreProducts,
            swiftSettings: mainActorByDefault
        ),
    ]
)
