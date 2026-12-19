import XCTest
#if canImport(CercisKit)
@testable import CercisKit
#else
@testable import Cercis
#endif

/// Importer-semantiek uit docs/OPEN-FORMAT.md: "adds and replaces by
/// identity". Alle tests draaien op een in-memory database.
final class OpenFormatImporterTests: XCTestCase {
    var store: TodayStore!
    var importer: OpenFormatImporter!

    override func setUpWithError() throws {
        store = try TodayStore(db: SqliteWrapper(path: ":memory:"))
        importer = OpenFormatImporter(store: store)
    }

    private let validJSON = """
    {
      "format": "openconnect-backup",
      "version": 1,
      "createdAt": "2026-12-12T08:00:00Z",
      "activities": [
        {"id": "a1", "source": "import", "name": "Testloop", "sport": "running",
         "startTime": "2026-12-12T07:00:00Z", "durationS": 1800, "distanceM": 5000,
         "elevationGainM": 25, "avgHr": 150}
      ],
      "daily": [
        {"date": "2026-12-12", "steps": 9000, "stepsGoal": 10000, "distanceM": 6500,
         "activeKcal": 420, "floorsClimbed": 6, "moderateIntensityMin": 35,
         "vigorousIntensityMin": 10, "restingHr": 54}
      ],
      "sleep": [
        {"date": "2026-12-12", "durationS": 27000, "deepS": 5400, "lightS": 14400,
         "remS": 5400, "awakeS": 1800, "score": 85}
      ]
    }
    """

    func testImportAddsNewRecords() throws {
        let result = try importer.importBackup(data: Data(validJSON.utf8))
        XCTAssertEqual(result.added, 3)
        XCTAssertEqual(result.replaced, 0)
        XCTAssertEqual(result.skipped, 0)
        XCTAssertTrue(result.errors.isEmpty)
        let counts = try store.counts()
        XCTAssertEqual(counts.activities, 1)
        XCTAssertEqual(counts.daily, 1)
        XCTAssertEqual(counts.sleep, 1)
        XCTAssertEqual(try store.schemaSubsetMarker(), "1")
    }

    func testReimportReplacesByIdentity() throws {
        _ = try importer.importBackup(data: Data(validJSON.utf8))
        let updated = validJSON.replacingOccurrences(of: "Testloop", with: "Testloop (bijgewerkt)")
        let result = try importer.importBackup(data: Data(updated.utf8))
        XCTAssertEqual(result.added, 0)
        XCTAssertEqual(result.replaced, 3)
        let counts = try store.counts()
        XCTAssertEqual(counts.activities, 1)
        XCTAssertEqual(counts.daily, 1)
        XCTAssertEqual(counts.sleep, 1)
        let snapshot = try store.snapshot(today: "2026-12-12")
        XCTAssertEqual(snapshot.lastActivity?.name, "Testloop (bijgewerkt)")
        XCTAssertEqual(snapshot.daily?.steps, 9000)
        XCTAssertEqual(snapshot.sleep?.score, 85)
    }

    func testWrongFormatIsRefused() {
        let json = validJSON.replacingOccurrences(of: "openconnect-backup", with: "iets-anders")
        XCTAssertThrowsError(try importer.importBackup(data: Data(json.utf8))) { error in
            XCTAssertEqual(error as? ImportError, .wrongFormat("iets-anders"))
        }
    }

    func testUnsupportedVersionIsRefused() {
        let json = validJSON.replacingOccurrences(of: "\"version\": 1", with: "\"version\": 2")
        XCTAssertThrowsError(try importer.importBackup(data: Data(json.utf8))) { error in
            XCTAssertEqual(error as? ImportError, .unsupportedVersion(2))
        }
    }

    func testCorruptDataThrowsInsteadOfCrashing() {
        XCTAssertThrowsError(try importer.importBackup(data: Data("{ dit is geen json".utf8)))
        XCTAssertThrowsError(try importer.importBackup(data: Data()))
    }

    func testRecordWithoutIdentityIsSkippedNotFatal() throws {
        let json = """
        {"format": "openconnect-backup", "version": 1,
         "activities": [
           {"source": "import", "name": "Zonder id", "sport": "running",
            "startTime": "2026-12-12T07:00:00Z", "durationS": 600, "distanceM": 1000,
            "elevationGainM": 0},
           {"id": "ok-1", "source": "import", "name": "Met id", "sport": "walking",
            "startTime": "2026-12-12T08:00:00Z", "durationS": 1200, "distanceM": 1500,
            "elevationGainM": 5}
         ]}
        """
        let result = try importer.importBackup(data: Data(json.utf8))
        XCTAssertEqual(result.added, 1)
        XCTAssertEqual(result.skipped, 1)
        XCTAssertEqual(result.errors.count, 1)
    }

    func testBundledFixtureImports() throws {
        #if canImport(CercisKit)
        let bundle = Bundle.module
        #else
        let bundle = Bundle(for: OpenFormatImporterTests.self)
        #endif
        let url = try XCTUnwrap(
            bundle.url(forResource: "backup-sample", withExtension: "json"),
            "backup-sample.json moet in de testbundel zitten (zie CercisTests/Fixtures)"
        )
        let result = try importer.importBackup(from: url)
        XCTAssertEqual(result.added, 7) // 3 activiteiten + 2 dagen + 2 nachten
        let counts = try store.counts()
        XCTAssertEqual(counts.activities, 3)
        XCTAssertEqual(counts.daily, 2)
        XCTAssertEqual(counts.sleep, 2)
    }

    func testDemoSeedLoadsAndClears() throws {
        let today = Date()
        let result = try DemoSeed.loadDemoData(store: store, today: today)
        XCTAssertEqual(result.added, 12 + 14 + 14)
        var counts = try store.counts()
        XCTAssertEqual(counts.activities, 12)
        XCTAssertEqual(counts.daily, 14)
        XCTAssertEqual(counts.sleep, 14)

        // Opnieuw laden vervangt op identiteit in plaats van te verdubbelen.
        _ = try DemoSeed.loadDemoData(store: store, today: today)
        counts = try store.counts()
        XCTAssertEqual(counts.activities, 12)

        try store.deleteDemoData()
        counts = try store.counts()
        XCTAssertEqual(counts.activities, 0)
        XCTAssertEqual(counts.daily, 0)
        XCTAssertEqual(counts.sleep, 0)
    }
}
