import Foundation
import SQLite3

/// SQLite destructor die zegt: "kopieer de bytes, ik bewaar ze niet".
/// Zo staat SQLITE_TRANSIENT ook in C; Swift kan de macro niet direct
/// gebruiken, dus deze bitcast is de gangbare omweg (zie de C-API).
private let sqliteTransient: sqlite3_destructor_type =
    unsafeBitCast(-1, to: sqlite3_destructor_type.self)

enum SqliteError: Error, LocalizedError {
    case openFailed(String)
    case prepareFailed(String)
    case stepFailed(String)
    case bindFailed(String)
    case transactionFailed(String)

    var errorDescription: String? {
        switch self {
        case .openFailed(let message): return "Database openen mislukt: \(message)"
        case .prepareFailed(let message): return "SQL voorbereiden mislukt: \(message)"
        case .stepFailed(let message): return "SQL uitvoeren mislukt: \(message)"
        case .bindFailed(let message): return "Parameter binden mislukt: \(message)"
        case .transactionFailed(let message): return "Transactie mislukt: \(message)"
        }
    }
}

/// Dunne wrapper rond de C-API van SQLite3 (libsqlite3 uit de iOS-SDK,
/// geen SPM-dependency, geen ORM).
///
/// Bewust klein en dom:
/// - `execute(sql, bindings)` voor statements zonder resultaatrijen;
/// - `query(sql, bindings)` geeft rijen als `[String: Any?]` op kolomnaam
///   (Int64 / Double / String / Data, of nil bij SQL NULL);
/// - `transaction { }` wikkelt een blok in BEGIN IMMEDIATE / COMMIT en
///   doet ROLLBACK bij een fout.
///
/// Alleen vanaf één thread tegelijk gebruiken (de app doet alle database-
/// werk op de main actor). De verbinding wordt geopend met
/// SQLITE_OPEN_FULLMUTEX; WAL staat aan voor normale bestanden
/// (bij ":memory:" blijft de modus "memory", dat is prima voor tests).
final class SqliteWrapper {
    private var db: OpaquePointer?
    let path: String

    init(path: String) throws {
        self.path = path
        var opened: OpaquePointer?
        let flags = SQLITE_OPEN_READWRITE | SQLITE_OPEN_CREATE | SQLITE_OPEN_FULLMUTEX
        let rc = sqlite3_open_v2(path, &opened, flags, nil)
        guard rc == SQLITE_OK, let opened else {
            let message = opened.map { String(cString: sqlite3_errmsg($0)) } ?? "onbekende fout"
            if let opened { sqlite3_close(opened) }
            throw SqliteError.openFailed("rc=\(rc): \(message)")
        }
        db = opened
        try execute("PRAGMA journal_mode=WAL;")
        try execute("PRAGMA foreign_keys=ON;")
    }

    deinit {
        if let db { sqlite3_close(db) }
    }

    /// Voert één statement uit dat geen rijen teruggeeft (DDL, INSERT, ...).
    /// `bindings` vult de `?`-parameters op volgorde.
    func execute(_ sql: String, bindings: [Any?] = []) throws {
        let stmt = try prepare(sql)
        defer { sqlite3_finalize(stmt) }
        try bindAll(stmt, bindings)
        let rc = sqlite3_step(stmt)
        guard rc == SQLITE_DONE || rc == SQLITE_ROW else {
            throw SqliteError.stepFailed("\(describe(stmt)) \(sql)")
        }
    }

    /// Voert één SELECT uit en geeft alle rijen terug op kolomnaam.
    /// SQL NULL wordt een expliciete nil-waarde in de rij.
    func query(_ sql: String, bindings: [Any?] = []) throws -> [[String: Any?]] {
        let stmt = try prepare(sql)
        defer { sqlite3_finalize(stmt) }
        try bindAll(stmt, bindings)
        var rows: [[String: Any?]] = []
        while true {
            let rc = sqlite3_step(stmt)
            if rc == SQLITE_DONE { break }
            guard rc == SQLITE_ROW else {
                throw SqliteError.stepFailed("\(describe(stmt)) \(sql)")
            }
            var row: [String: Any?] = [:]
            let count = sqlite3_column_count(stmt)
            for i in 0..<count {
                guard let namePtr = sqlite3_column_name(stmt, i) else { continue }
                let name = String(cString: namePtr)
                switch sqlite3_column_type(stmt, i) {
                case SQLITE_INTEGER:
                    row[name] = Int64(sqlite3_column_int64(stmt, i))
                case SQLITE_FLOAT:
                    row[name] = sqlite3_column_double(stmt, i)
                case SQLITE_TEXT:
                    if let textPtr = sqlite3_column_text(stmt, i) {
                        let bytes = sqlite3_column_bytes(stmt, i)
                        let buffer = UnsafeBufferPointer(start: textPtr, count: Int(bytes))
                        row[name] = String(decoding: buffer, as: UTF8.self)
                    } else {
                        row.updateValue(nil, forKey: name)
                    }
                case SQLITE_BLOB:
                    if let blobPtr = sqlite3_column_blob(stmt, i) {
                        let bytes = sqlite3_column_bytes(stmt, i)
                        row[name] = Data(bytes: blobPtr, count: Int(bytes))
                    } else {
                        row.updateValue(nil, forKey: name)
                    }
                default:
                    row.updateValue(nil, forKey: name)
                }
            }
            rows.append(row)
        }
        return rows
    }

    /// Bestaat er minstens één rij voor deze SELECT?
    func exists(_ sql: String, bindings: [Any?] = []) throws -> Bool {
        !(try query(sql, bindings: bindings).isEmpty)
    }

    /// Voert `block` uit in één transactie. Gooit het blok, dan volgt een
    /// ROLLBACK en wordt dezelfde fout opnieuw gegooid.
    func transaction<T>(_ block: () throws -> T) throws -> T {
        try execute("BEGIN IMMEDIATE")
        do {
            let result = try block()
            try execute("COMMIT")
            return result
        } catch {
            try? execute("ROLLBACK")
            throw error
        }
    }

    // MARK: - Intern

    private func prepare(_ sql: String) throws -> OpaquePointer {
        guard let db else { throw SqliteError.prepareFailed("database is gesloten") }
        var stmt: OpaquePointer?
        let rc = sqlite3_prepare_v2(db, sql, -1, &stmt, nil)
        guard rc == SQLITE_OK, let stmt else {
            throw SqliteError.prepareFailed("\(String(cString: sqlite3_errmsg(db))) \(sql)")
        }
        return stmt
    }

    private func bindAll(_ stmt: OpaquePointer, _ bindings: [Any?]) throws {
        for (index, binding) in bindings.enumerated() {
            let position = Int32(index + 1)
            let rc: Int32
            switch binding {
            case .none:
                rc = sqlite3_bind_null(stmt, position)
            case .some(let value):
                if let text = value as? String {
                    rc = sqlite3_bind_text(stmt, position, text, -1, sqliteTransient)
                } else if let flag = value as? Bool {
                    rc = sqlite3_bind_int64(stmt, position, flag ? 1 : 0)
                } else if let int = value as? Int {
                    rc = sqlite3_bind_int64(stmt, position, Int64(int))
                } else if let int64 = value as? Int64 {
                    rc = sqlite3_bind_int64(stmt, position, int64)
                } else if let double = value as? Double {
                    rc = sqlite3_bind_double(stmt, position, double)
                } else if let data = value as? Data {
                    rc = data.withUnsafeBytes { raw in
                        sqlite3_bind_blob(stmt, position, raw.baseAddress, Int32(raw.count), sqliteTransient)
                    }
                } else {
                    throw SqliteError.bindFailed("type \(type(of: value)) wordt niet ondersteund")
                }
            }
            guard rc == SQLITE_OK else {
                throw SqliteError.bindFailed("\(describe(stmt)) op parameter \(position)")
            }
        }
    }

    private func describe(_ stmt: OpaquePointer) -> String {
        guard let db else { return "database gesloten" }
        return String(cString: sqlite3_errmsg(db))
    }
}

/// Het standaardpad van de concept-database:
/// `<Application Support>/Cercis/cercis.sqlite`.
enum SqliteDatabaseLocation {
    static func defaultPath() throws -> String {
        let support = try FileManager.default.url(
            for: .applicationSupportDirectory,
            in: .userDomainMask,
            appropriateFor: nil,
            create: true
        )
        let dir = support.appendingPathComponent("Cercis", isDirectory: true)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        return dir.appendingPathComponent("cercis.sqlite").path
    }
}
