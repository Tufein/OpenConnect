"""J2 (v1.30.0): ``openconnect import export.zip`` with the phone app's archive rules.

The archives are built here the way Garmin and Strava write them: FIT files inside a ZIP inside
the export, ``.fit.gz`` and ``.gpx.gz`` members, CSV and JSON next to the activities.
"""

import gzip
import io
import zipfile
from datetime import UTC, datetime, timedelta

import pytest

from openconnect.cli import main
from openconnect.formats import export_activity
from openconnect.services.archive import NEAR_SECONDS, Limits, import_archive
from openconnect.storage.db import Database
from openconnect.storage.repository import Repository
from tests.factories import make_activity

T0 = datetime(2026, 5, 2, 7, 0, 0, tzinfo=UTC)


def run_at(hours: float, n: int = 30):
    start = T0 + timedelta(hours=hours)
    return make_activity(id=f"garmin:{int(hours * 100)}", start=start, n=n)


def file_of(activity, fmt: str) -> bytes:
    return export_activity(activity, fmt)[0]


def zip_of(members: dict[str, bytes]) -> bytes:
    out = io.BytesIO()
    with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as z:
        for name, data in members.items():
            z.writestr(name, data)
    return out.getvalue()


@pytest.fixture
def repo(tmp_path):
    return Repository(Database(str(tmp_path / "oc.db")))


def garmin_export() -> bytes:
    """Garmin keeps the watch's FIT files in UploadedFiles_*.zip inside the export."""
    inner = zip_of(
        {
            "a.fit": file_of(run_at(0), "fit"),
            "b.fit": file_of(run_at(24), "fit"),
        }
    )
    return zip_of(
        {
            "DI_CONNECT/DI-Connect-Uploaded-Files/UploadedFiles_0-_Part1.zip": inner,
            "DI_CONNECT/DI-Connect-Fitness/user_summarizedActivities.json": b'[{"x": 1}]',
            "DI_CONNECT/photo.jpg": b"\xff\xd8\xff\xe0 not really a photo",
        }
    )


def strava_export() -> bytes:
    """Strava writes activities/123.fit.gz, .gpx.gz and plain .tcx, with activities.csv."""
    return zip_of(
        {
            "activities/1.fit.gz": gzip.compress(file_of(run_at(48), "fit")),
            "activities/2.gpx.gz": gzip.compress(file_of(run_at(72), "gpx")),
            "activities/3.tcx": file_of(run_at(96), "tcx"),
            "activities.csv": b"Activity ID,Activity Name\n1,Morning\n",
        }
    )


def test_a_garmin_export_brings_in_the_fit_files_from_the_zip_inside(repo):
    report = import_archive(io.BytesIO(garmin_export()), repo)
    assert report.imported == 2
    assert report.skipped == 2  # the JSON and the photo
    assert report.failure_count == 0
    assert report.first == T0 and report.last == T0 + timedelta(hours=24)
    assert repo.count_activities() == 2


def test_a_strava_export_reads_gzip_members_and_all_three_formats(repo):
    report = import_archive(io.BytesIO(strava_export()), repo)
    assert report.imported == 3
    assert report.skipped == 1  # activities.csv
    assert report.failure_count == 0


def test_importing_the_same_archive_twice_adds_nothing(repo):
    import_archive(io.BytesIO(strava_export()), repo)
    again = import_archive(io.BytesIO(strava_export()), repo)
    assert again.imported == 0 and again.already_there == 3
    assert repo.count_activities() == 3


def test_a_training_already_there_from_another_source_is_never_overwritten(repo):
    # The watch's copy is stored under another id with a name of its own, 60 s from the file's.
    mine = make_activity(id="watch:7", start=T0 + timedelta(seconds=60), name="Run with Sam")
    repo.upsert_activity(mine)
    report = import_archive(io.BytesIO(zip_of({"x.gpx": file_of(run_at(0), "gpx")})), repo)
    assert report.imported == 0 and report.already_there == 1
    assert repo.get_activity("watch:7").name == "Run with Sam"
    assert repo.count_activities() == 1


def test_ninety_one_seconds_away_is_a_different_training(repo):
    repo.upsert_activity(
        make_activity(id="watch:8", start=T0 + timedelta(seconds=NEAR_SECONDS + 1))
    )
    report = import_archive(io.BytesIO(zip_of({"x.gpx": file_of(run_at(0), "gpx")})), repo)
    assert report.imported == 1


def test_the_same_training_twice_in_one_archive_comes_in_once(repo):
    # Garmin's FIT and Strava's GPX of one run, both in one folder of exports.
    archive = zip_of({"a.fit": file_of(run_at(0), "fit"), "b.gpx": file_of(run_at(0), "gpx")})
    report = import_archive(io.BytesIO(archive), repo)
    assert report.imported == 1 and report.already_there == 1


def test_a_broken_file_is_named_and_the_rest_comes_in(repo):
    archive = zip_of(
        {
            "broken.gpx": b"<?xml version='1.0'?><gpx><trk><trkseg><trkpt lat='x'",
            "good.tcx": file_of(run_at(0), "tcx"),
            "bad.fit.gz": b"\x1f\x8b\x08\x00 not gzip at all",
        }
    )
    report = import_archive(io.BytesIO(archive), repo)
    assert report.imported == 1
    names = [name for name, _ in report.failures]
    assert "broken.gpx" in names and "bad.fit.gz" in names
    assert report.failure_count == 2


def test_a_backup_inside_is_reported_not_read(repo):
    report = import_archive(io.BytesIO(zip_of({"cercis.ocbak": gzip.compress(b"{}")})), repo)
    assert report.backup_inside and report.imported == 0 and report.failure_count == 0


def test_a_file_over_the_limit_is_a_failure_and_the_walk_goes_on(repo):
    big = file_of(run_at(0, n=600), "gpx")
    small = file_of(run_at(24), "tcx")
    limits = Limits(max_file_bytes=len(big) - 1)
    report = import_archive(io.BytesIO(zip_of({"big.gpx": big, "small.tcx": small})), repo, limits)
    assert report.imported == 1
    assert report.failures[0][0] == "big.gpx" and "larger than" in report.failures[0][1]


def test_a_zip_bomb_stops_at_the_total_and_keeps_what_came_in(repo):
    members = {f"{i}.tcx": file_of(run_at(i * 24), "tcx") for i in range(5)}
    one = len(members["0.tcx"])
    report = import_archive(io.BytesIO(zip_of(members)), repo, Limits(max_total_bytes=one * 2))
    assert report.stopped == "too large"
    assert 1 <= report.imported <= 2


def test_too_many_files_stops(repo):
    members = {f"{i}.txt": b"x" for i in range(10)}
    report = import_archive(io.BytesIO(zip_of(members)), repo, Limits(max_entries=4))
    assert report.stopped == "too many files" and report.entries == 4


def test_zips_nested_deeper_than_the_limit_are_refused(repo):
    data = file_of(run_at(0), "gpx")
    archive = zip_of({"x.gpx": data})
    for level in range(4):
        archive = zip_of({f"level{level}.zip": archive})
    report = import_archive(io.BytesIO(archive), repo)
    assert report.imported == 0
    assert any("inside each other" in reason for _, reason in report.failures)


def test_a_gzip_inside_a_gzip_is_refused(repo):
    twice = gzip.compress(gzip.compress(file_of(run_at(0), "gpx")))
    report = import_archive(io.BytesIO(zip_of({"x.gpx.gz.gz": twice})), repo)
    assert report.imported == 0 and report.failure_count == 1


def test_a_zip_that_is_not_one_is_a_failure_not_a_crash(repo):
    report = import_archive(io.BytesIO(b"PK\x03\x04 but then nothing"), repo)
    assert report.failure_count == 1 and report.imported == 0


def test_member_names_with_dots_are_only_labels(repo, tmp_path):
    report = import_archive(io.BytesIO(zip_of({"../../evil.gpx": file_of(run_at(0), "gpx")})), repo)
    assert report.imported == 1
    assert not (tmp_path.parent / "evil.gpx").exists()


# ------------------------------------------------------------------ the command line


def run_cli(args, tmp_path, capsys):
    code = main(args, env={"OPENCONNECT_DB": str(tmp_path / "cli.db")})
    out = capsys.readouterr()
    return code, out.out, out.err


def test_the_command_imports_an_archive_and_says_what_it_did(tmp_path, capsys):
    path = tmp_path / "export.zip"
    path.write_bytes(strava_export())
    code, out, _ = run_cli(["import", str(path)], tmp_path, capsys)
    assert code == 0
    assert "export.zip:" in out and "new: 3" in out and "already there: 0" in out
    code, out, _ = run_cli(["import", str(path)], tmp_path, capsys)
    assert code == 0 and "new: 0" in out and "already there: 3" in out


def test_the_command_fails_when_a_file_in_the_archive_failed(tmp_path, capsys):
    path = tmp_path / "export.zip"
    path.write_bytes(zip_of({"broken.gpx": b"<gpx><trk", "ok.tcx": file_of(run_at(0), "tcx")}))
    code, out, _ = run_cli(["import", str(path)], tmp_path, capsys)
    assert code == 1 and "new: 1" in out and "broken.gpx" in out


def test_a_zip_without_the_zip_name_is_still_read_as_an_archive(tmp_path, capsys):
    path = tmp_path / "download"
    path.write_bytes(strava_export())
    code, out, _ = run_cli(["import", str(path)], tmp_path, capsys)
    assert code == 0 and "new: 3" in out
