// swift-tools-version: 6.0
// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

// For xtool on Linux (CONTRIBUTING.md, "iOS without a Mac"). Releases use project.yml.
import PackageDescription

let package = Package(
    name: "eTimetable",
    defaultLocalization: "ro",
    platforms: [.iOS(.v17)],
    products: [.library(name: "eTimetable", targets: ["eTimetable"])],
    targets: [
        // built by CI's ios job; Kotlin links it only on a Mac
        .binaryTarget(name: "Shared", path: "Frameworks/Shared.xcframework"),
        .target(
            name: "eTimetable",
            dependencies: ["Shared"],
            path: "iosApp",
            resources: [.process("Resources")],
            linkerSettings: [.linkedLibrary("sqlite3")]
        ),
    ],
    swiftLanguageModes: [.v5]
)
