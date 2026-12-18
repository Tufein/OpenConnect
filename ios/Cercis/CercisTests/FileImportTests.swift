import XCTest
#if canImport(CercisKit)
@testable import CercisKit
#else
@testable import Cercis
#endif

/// De gekozen FIT/GPX/TCX-optie: GPX/TCX leveren een samenvattende
/// activiteit; FIT wordt aan de header herkend en eerlijk geweigerd.
final class FileImportTests: XCTestCase {
    var store: TodayStore!

    override func setUpWithError() throws {
        store = try TodayStore(db: SqliteWrapper(path: ":memory:"))
    }

    func testGPXSummaryImport() throws {
        let gpx = """
        <?xml version="1.0" encoding="UTF-8"?>
        <gpx version="1.1" creator="test" xmlns="http://www.topografix.com/GPX/1/1">
          <trk><name>Testrit</name><trkseg>
            <trkpt lat="52.0000" lon="5.0000"><time>2026-12-12T07:00:00Z</time><ele>10</ele></trkpt>
            <trkpt lat="52.0100" lon="5.0000"><time>2026-12-12T07:30:00Z</time><ele>15</ele></trkpt>
            <trkpt lat="52.0200" lon="5.0000"><time>2026-12-12T08:00:00Z</time><ele>12</ele></trkpt>
          </trkseg></trk>
        </gpx>
        """
        let result = try FileSummaryImporter.importSummary(
            data: Data(gpx.utf8), format: "gpx", store: store
        )
        XCTAssertEqual(result.added, 1)
        let activities = try store.recentActivities(limit: 5)
        XCTAssertEqual(activities.count, 1)
        let activity = try XCTUnwrap(activities.first)
        XCTAssertEqual(activity.name, "Testrit")
        XCTAssertEqual(activity.source, "gpx-import")
        XCTAssertEqual(activity.durationS, 3600, accuracy: 1)
        XCTAssertGreaterThan(activity.distanceM, 2000) // ~2 × 0,01° breedtegraad
        XCTAssertEqual(activity.elevationGainM, 5, accuracy: 0.1)

        // Zelfde bestand opnieuw: vervangen op identiteit, geen duplicaat.
        let again = try FileSummaryImporter.importSummary(
            data: Data(gpx.utf8), format: "gpx", store: store
        )
        XCTAssertEqual(again.replaced, 1)
        XCTAssertEqual(try store.counts().activities, 1)
    }

    func testTCXSummaryImport() throws {
        let tcx = """
        <?xml version="1.0" encoding="UTF-8"?>
        <TrainingCenterDatabase xmlns="http://www.garmin.com/xmlschemas/TrainingCenterDatabase/v2">
          <Activities>
            <Activity Sport="Running">
              <Id>2026-12-12T07:00:00Z</Id>
              <Lap StartTime="2026-12-12T07:00:00Z">
                <TotalTimeSeconds>1800</TotalTimeSeconds>
                <DistanceMeters>5000</DistanceMeters>
                <MaximumHeartRateBpm><Value>152</Value></MaximumHeartRateBpm>
              </Lap>
            </Activity>
          </Activities>
        </TrainingCenterDatabase>
        """
        let result = try FileSummaryImporter.importSummary(
            data: Data(tcx.utf8), format: "tcx", store: store
        )
        XCTAssertEqual(result.added, 1)
        let activity = try XCTUnwrap(try store.recentActivities(limit: 5).first)
        XCTAssertEqual(activity.sport, "running")
        XCTAssertEqual(activity.source, "tcx-import")
        XCTAssertEqual(activity.durationS, 1800, accuracy: 0.1)
        XCTAssertEqual(activity.distanceM, 5000, accuracy: 0.1)
        XCTAssertEqual(activity.maxHr, 152)
    }

    func testFITHeaderIsHonestlyRefused() {
        // Minimale geldige FIT-header: 14 bytes, ".FIT" op offset 8.
        var header = Data([14, 32, 0, 0, 0, 0, 0, 0])
        header.append(Data(".FIT".utf8))
        header.append(Data([0, 0]))
        XCTAssertThrowsError(try FileSummaryImporter.importFIT(data: header)) { error in
            XCTAssertEqual(error as? ImportError, .fitUnsupported)
        }
    }

    func testInvalidFITHeaderIsCorrupt() {
        XCTAssertThrowsError(
            try FileSummaryImporter.importFIT(data: Data("dit is geen fit-bestand".utf8))
        )
        XCTAssertThrowsError(try FileSummaryImporter.importFIT(data: Data([1, 2, 3])))
    }

    func testEmptyGPXIsSkippedNotFatal() throws {
        let gpx = """
        <?xml version="1.0" encoding="UTF-8"?>
        <gpx version="1.1" xmlns="http://www.topografix.com/GPX/1/1"><trk><name>Leeg</name></trk></gpx>
        """
        let result = try FileSummaryImporter.importSummary(
            data: Data(gpx.utf8), format: "gpx", store: store
        )
        XCTAssertEqual(result.skipped, 1)
        XCTAssertEqual(try store.counts().activities, 0)
    }
}
