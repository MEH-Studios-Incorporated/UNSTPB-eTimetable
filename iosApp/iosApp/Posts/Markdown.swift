// Copyright (c) 2026 Multimedia Entertainment Hub LLC
// SPDX-License-Identifier: LicenseRef-Proprietary

import SwiftUI

/// The Markdown the dashboard documents (docs/guides/administrare.md): paragraphs, "-" lists,
/// **bold**, *italic* and [links](https://...). Anything else shows as written.
struct MarkdownText: View {
    let source: String

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            ForEach(Array(Markdown.blocks(source).enumerated()), id: \.offset) { _, block in
                if block.isList {
                    VStack(alignment: .leading, spacing: 6) {
                        ForEach(Array(block.lines.enumerated()), id: \.offset) { _, line in
                            HStack(alignment: .firstTextBaseline, spacing: 8) {
                                Text("•").accessibilityHidden(true)
                                Text(Markdown.inline(line))
                            }
                        }
                    }
                } else {
                    Text(Markdown.inline(block.lines.joined(separator: " ")))
                }
            }
        }
        .fixedSize(horizontal: false, vertical: true)
        .textSelection(.enabled)
    }
}

enum Markdown {
    struct Block {
        let isList: Bool
        var lines: [String]
    }

    // computed, because a Regex is not Sendable
    private static var marks: Regex<(Substring, Substring?, Substring?, Substring?, Substring?)> {
        #/\*\*(.+?)\*\*|\*(.+?)\*|\[([^\]]+)\]\((https?://[^)\s]+)\)/#
    }
    private static var listItem: Regex<Substring> { #/^\s*[-*]\s+/# }

    /// Paragraphs and lists; a list may follow a line of text without a blank line between.
    static func blocks(_ source: String) -> [Block] {
        var result: [Block] = []
        var open = false
        for raw in source.split(omittingEmptySubsequences: false, whereSeparator: \.isNewline) {
            let line = raw.trimmingCharacters(in: .whitespaces)
            if line.isEmpty {
                open = false
                continue
            }
            let isList = raw.prefixMatch(of: listItem) != nil
            let content = isList ? String(raw.trimmingPrefix(listItem)) : line
            if open, let last = result.last, last.isList == isList {
                result[result.count - 1].lines.append(content)
            } else {
                result.append(Block(isList: isList, lines: [content]))
                open = true
            }
        }
        return result
    }

    static func inline(_ source: String) -> AttributedString {
        var result = AttributedString()
        var at = source.startIndex
        for match in source.matches(of: marks) {
            result += AttributedString(source[at..<match.range.lowerBound])
            if let bold = match.output.1 {
                var part = AttributedString(bold)
                part.font = .etButton
                result += part
            } else if let italic = match.output.2 {
                var part = AttributedString(italic)
                part.font = .etBody.italic()
                result += part
            } else if let label = match.output.3, let address = match.output.4 {
                var part = AttributedString(label)
                part.link = URL(string: String(address))
                part.underlineStyle = .single
                result += part
            }
            at = match.range.upperBound
        }
        return result + AttributedString(source[at...])
    }

    /// The text without its marks, for previews of a line or two.
    static func preview(_ source: String) -> String {
        blocks(source).flatMap(\.lines).map { String(inline($0).characters) }.joined(separator: " ")
    }
}
