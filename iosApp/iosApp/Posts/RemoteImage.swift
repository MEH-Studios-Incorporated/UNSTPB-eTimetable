// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import SwiftUI
import UIKit

/// A picture from the server, on a plain surface while it loads. The server names a picture
/// after its content and lets it be kept for a year, so the phone's cache serves it offline.
struct RemoteImage: View {
    let path: String
    var fills = false
    @EnvironmentObject private var model: AppModel
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var image: UIImage?
    @State private var loadedPath: String?

    /// Room for the pictures of a semester; the default cache drops them after a few.
    static func makeRoomInCache() {
        URLCache.shared = URLCache(memoryCapacity: 16 << 20, diskCapacity: 256 << 20)
    }

    var body: some View {
        // the picture sits in an overlay so that a cropped one never widens the page
        Color.etSurfaceAlt
            .overlay {
                if let image {
                    Image(uiImage: image).resizable().aspectRatio(contentMode: fills ? .fill : .fit)
                        .transition(.opacity)
                }
            }
            .clipped()
            .task(id: "\(path) \(model.online)") { await load() }
    }

    private func load() async {
        guard loadedPath != path, let url = URL(string: model.imageAddress(path)),
            let (data, response) = try? await URLSession.shared.data(from: url),
            (response as? HTTPURLResponse)?.statusCode == 200,
            let loaded = await UIImage(data: data)?.byPreparingForDisplay()
        else { return }
        withAnimation(reduceMotion ? nil : .easeInOut(duration: 0.15)) { image = loaded }
        loadedPath = path
    }
}
