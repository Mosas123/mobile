import Foundation

enum Romaji {
    static func hasJapanese(_ s: String) -> Bool {
        s.unicodeScalars.contains { isJapanese($0) }
    }

    private static func isJapanese(_ c: Unicode.Scalar) -> Bool {
        switch c.value {
        case 0x3040...0x30FF, 0x31F0...0x31FF, 0x3400...0x4DBF, 0x4E00...0x9FFF, 0xF900...0xFAFF, 0xFF66...0xFF9F, 0x2E80...0x2FDF: true
        default: false
        }
    }

    static func convert(_ text: String) -> String {
        guard hasJapanese(text) else { return text }
        let s = text.precomposedStringWithCompatibilityMapping as NSString
        let tokenizer = CFStringTokenizerCreate(nil, s as CFString, CFRange(location: 0, length: s.length), kCFStringTokenizerUnitWord, Locale(identifier: "ja") as CFLocale)
        var out = ""
        var last = 0
        var spaced = false
        while !CFStringTokenizerAdvanceToNextToken(tokenizer).isEmpty {
            let r = CFStringTokenizerGetCurrentTokenRange(tokenizer)
            if r.location > last {
                out += s.substring(with: NSRange(location: last, length: r.location - last))
                spaced = false
            }
            let token = s.substring(with: NSRange(location: r.location, length: r.length))
            if hasJapanese(token) {
                let latin = CFStringTokenizerCopyCurrentTokenAttribute(tokenizer, kCFStringTokenizerAttributeLatinTranscription) as? String
                if spaced || (!out.isEmpty && !out.hasSuffix(" ")) { out += " " }
                out += latin ?? kana(token)
                spaced = true
            } else {
                if spaced, token.first?.isLetter == true || token.first?.isNumber == true { out += " " }
                out += token
                spaced = false
            }
            last = r.location + r.length
        }
        if last < s.length { out += s.substring(from: last) }
        return kana(out).split(whereSeparator: \.isWhitespace).joined(separator: " ")
    }

    private static func kana(_ s: String) -> String {
        var t = s
        if let h = t.applyingTransform(.latinToHiragana, reverse: true) { t = h }
        if let k = t.applyingTransform(.latinToKatakana, reverse: true) { t = k }
        return t
    }
}
