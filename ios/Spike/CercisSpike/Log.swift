// Cercis iOS Phase 0 spike - throwaway logger.
// OpenConnect, SPDX-License-Identifier: AGPL-3.0-or-later
//
// A very small append-only log: every line goes to the console (visible in the
// Xcode console) and to a file in the app's Documents folder, so the run can be
// sent back after the fact. No dependencies, nothing shared with the app.

import Foundation

final class SpikeLog {
    static let shared = SpikeLog()

    private let queue = DispatchQueue(label: "nl.tufein.cercis.spike.log")
    private var handle: FileHandle?
    private var name: String = "?"
    private let formatter: DateFormatter

    private init() {
        formatter = DateFormatter()
        formatter.dateFormat = "yyyy-MM-dd HH:mm:ss.SSS"
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.timeZone = TimeZone.current
        openFile()
    }

    private func openFile() {
        let fm = FileManager.default
        guard let docs = fm.urls(for: .documentDirectory, in: .userDomainMask).first else { return }
        let file = "spike-\(stamp()).log"
        let url = docs.appendingPathComponent(file)
        _ = fm.createFile(atPath: url.path, contents: nil)
        handle = try? FileHandle(forWritingTo: url)
        name = file
        log("=== Cercis iOS spike log started (\(file)) ===")
    }

    private func stamp() -> String {
        let f = DateFormatter()
        f.dateFormat = "yyyyMMdd-HHmmss"
        f.locale = Locale(identifier: "en_US_POSIX")
        return f.string(from: Date())
    }

    /// The file the log is written to; shown in the app so it can be found.
    var logFileName: String {
        queue.sync { name }
    }

    func log(_ message: String) {
        let line = "[\(formatter.string(from: Date()))] \(message)"
        queue.sync {
            print(line)
            if let handle {
                handle.write(Data((line + "\n").utf8))
            }
        }
    }

    /// Logs a byte array as hex, shortened so the log stays readable.
    func bytes(_ label: String, _ data: Data, limit: Int = 64) {
        let shown = data.prefix(limit)
        let hex = shown.map { String(format: "%02x", $0) }.joined(separator: " ")
        let more = data.count > limit ? " … (\(data.count) bytes in all)" : ""
        log("\(label): [\(hex)]\(more)")
    }
}
