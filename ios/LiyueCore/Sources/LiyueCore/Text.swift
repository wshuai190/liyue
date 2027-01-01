import Foundation

/// A compiled pattern with the few operations the title rules need.
struct Rx: @unchecked Sendable {
    struct Match { let range: NSRange; let groups: [String] }
    private let re, full: NSRegularExpression

    init(_ pattern: String, ignoreCase: Bool = false) {
        // Patterns are constants in this package; a broken one is a programming error.
        let options: NSRegularExpression.Options = ignoreCase ? [.caseInsensitive] : []
        re = try! NSRegularExpression(pattern: pattern, options: options)
        full = try! NSRegularExpression(pattern: "\\A(?:\(pattern))\\z", options: options)
    }

    private func whole(_ s: String) -> NSRange { NSRange(location: 0, length: (s as NSString).length) }

    func found(in s: String) -> Bool { re.firstMatch(in: s, range: whole(s)) != nil }

    func matchesAll(_ s: String) -> Bool { full.firstMatch(in: s, range: whole(s)) != nil }

    func all(in s: String) -> [Match] {
        let text = s as NSString
        return re.matches(in: s, range: whole(s)).map { m in
            Match(range: m.range, groups: (0..<m.numberOfRanges).map {
                m.range(at: $0).location == NSNotFound ? "" : text.substring(with: m.range(at: $0))
            })
        }
    }

    func first(in s: String) -> Match? { all(in: s).first }

    func replacing(in s: String, with text: String) -> String {
        re.stringByReplacingMatches(in: s, range: whole(s), withTemplate: NSRegularExpression.escapedTemplate(for: text))
    }

    func split(_ s: String) -> [String] {
        let text = s as NSString
        var out: [String] = [], at = 0
        for m in all(in: s) { out.append(text.substring(with: NSRange(location: at, length: m.range.location - at))); at = m.range.location + m.range.length }
        out.append(text.substring(from: at))
        return out
    }
}

extension String {
    var trimmed: String { trimmingCharacters(in: .whitespacesAndNewlines) }
    var nonEmpty: String? { isEmpty ? nil : self }
}

private let aliases = [("jay chou", "周杰伦"), ("yuning liu", "刘宇宁"), ("原声带", "ost")]

/// Lower-case, full-width folded, simplified Chinese: the form in which names are compared.
public func searchKey(_ text: String) -> String {
    let folded = text.precomposedStringWithCompatibilityMapping.lowercased()
    var key = folded.applyingTransform(StringTransform("Hant-Hans"), reverse: false) ?? folded
    for (from, to) in aliases { key = key.replacingOccurrences(of: from, with: to) }
    return key
}

private let separators = Rx("[\\s\\p{P}\\p{S}]+")
func squash(_ s: String) -> String { separators.replacing(in: searchKey(s), with: "") }
