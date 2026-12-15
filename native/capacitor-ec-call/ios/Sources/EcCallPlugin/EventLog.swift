import Foundation

/// Timing log for the Phase 0 test sheet. Persisted to a file so events that happen
/// while the app UI is not running (locked phone, app killed) are still visible later.
struct CallEventRecord: Codable {
    let type: String
    let callId: String?
    let at: Int64
    let detail: String?

    var dictionary: [String: Any] {
        var d: [String: Any] = ["type": type, "at": at]
        if let callId { d["callId"] = callId }
        if let detail { d["detail"] = detail }
        return d
    }
}

final class EventLog {
    private let url: URL
    private let lock = NSLock()
    private let maxEntries = 500

    init() {
        let dir = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        url = dir.appendingPathComponent("ec-call-events.json")
    }

    func append(_ record: CallEventRecord) {
        lock.lock(); defer { lock.unlock() }
        var all = readUnlocked()
        all.append(record)
        if all.count > maxEntries { all.removeFirst(all.count - maxEntries) }
        if let data = try? JSONEncoder().encode(all) {
            try? data.write(to: url, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
        }
    }

    func all() -> [CallEventRecord] {
        lock.lock(); defer { lock.unlock() }
        return readUnlocked()
    }

    func clear() {
        lock.lock(); defer { lock.unlock() }
        try? FileManager.default.removeItem(at: url)
    }

    private func readUnlocked() -> [CallEventRecord] {
        guard let data = try? Data(contentsOf: url) else { return [] }
        return (try? JSONDecoder().decode([CallEventRecord].self, from: data)) ?? []
    }
}
