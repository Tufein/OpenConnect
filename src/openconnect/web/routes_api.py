from __future__ import annotations

import base64
import hmac
import json
from datetime import date, datetime, timedelta
from urllib.parse import urlparse

import httpx
from fastapi import APIRouter, Depends, HTTPException, Query, Request, Response, UploadFile
from fastapi.responses import RedirectResponse
from starlette.concurrency import run_in_threadpool

from openconnect.ai.provider import ReportError
from openconnect.domain import Activity, DailySummary, GeneratedReport, Sport
from openconnect.formats import SUPPORTED_FORMATS, FormatError, export_activity, import_activity
from openconnect.formats.open_format import OpenFormatError
from openconnect.garmin.client import KINDS, GarminAPIError, GarminRateLimitError
from openconnect.garmin.ingest import IngestResult, ingest_payload
from openconnect.garmin.oauth import GarminAuthError
from openconnect.services.achievements import compute_achievements
from openconnect.services.phone_push import MAX_BODY_BYTES, PushTooLarge, push
from openconnect.services.records import activity_splits, best_efforts, personal_records
from openconnect.services.sync_relay import (
    RelayError,
    accept_envelope,
    accept_slot,
    validate_sender_registration,
    validate_workspace_id,
)
from openconnect.web.auth import same_text
from openconnect.web.context import AppContext

MAX_UPLOAD_BYTES = 25 * 1024 * 1024
MAX_RANGE_DAYS = 366
MAX_CALLBACK_BYTES = 5 * 1024 * 1024
SYNC_MAX_BODY_BYTES = MAX_UPLOAD_BYTES
SYNC_MAX_PULL_LIMIT = 1000

router = APIRouter(prefix="/api")


def get_ctx(request: Request) -> AppContext:
    return request.app.state.ctx


Ctx = Depends(get_ctx)


def activity_out(a: Activity, include_track: bool = False) -> dict:
    data = a.model_dump(mode="json", exclude=None if include_track else {"track"})
    data["pace_s_per_km"] = a.pace_s_per_km
    data["avg_speed_mps"] = a.avg_speed_mps
    return data


def report_out(report: GeneratedReport) -> dict:
    return report.model_dump(mode="json", exclude={"facts_hash"})


def date_range(start: date, end: date) -> tuple[date, date]:
    if end < start:
        raise HTTPException(422, "end must not be before start")
    if (end - start) > timedelta(days=MAX_RANGE_DAYS):
        raise HTTPException(422, f"range must not exceed {MAX_RANGE_DAYS} days")
    return start, end


def require_activity(ctx: AppContext, activity_id: str) -> Activity:
    activity = ctx.repo.get_activity(activity_id)
    if activity is None:
        raise HTTPException(404, "Activity not found")
    return activity


@router.get("/activities")
def list_activities(
    sport: Sport | None = None,
    limit: int = Query(50, ge=1, le=500),
    offset: int = Query(0, ge=0),
    ctx: AppContext = Ctx,
):
    return {
        "total": ctx.repo.count_activities(sport=sport),
        "items": [
            activity_out(a)
            for a in ctx.repo.list_activities(sport=sport, limit=limit, offset=offset)
        ],
    }


@router.get("/activities/{activity_id}")
def get_activity(activity_id: str, ctx: AppContext = Ctx):
    return activity_out(require_activity(ctx, activity_id), include_track=True)


@router.delete("/activities/{activity_id}", status_code=204)
def delete_activity(activity_id: str, ctx: AppContext = Ctx):
    if not ctx.repo.delete_activity(activity_id):
        raise HTTPException(404, "Activity not found")
    return Response(status_code=204)


@router.get("/activities/{activity_id}/splits")
def activity_kilometre_splits(activity_id: str, ctx: AppContext = Ctx):
    return activity_splits(require_activity(ctx, activity_id))


@router.get("/activities/{activity_id}/export")
def export(activity_id: str, format: str = "fit", ctx: AppContext = Ctx):
    activity = require_activity(ctx, activity_id)
    if format.lower() not in SUPPORTED_FORMATS:
        raise HTTPException(400, f"Unsupported format {format!r}; use one of {SUPPORTED_FORMATS}")
    try:
        data, content_type, filename = export_activity(activity, format)
    except FormatError as exc:
        raise HTTPException(422, str(exc)) from exc
    return Response(
        data,
        media_type=content_type,
        headers={"Content-Disposition": f'attachment; filename="{filename}"'},
    )


def store_upload(ctx: AppContext, file: UploadFile) -> tuple[Activity, bool]:
    data = file.file.read(MAX_UPLOAD_BYTES + 1)
    if len(data) > MAX_UPLOAD_BYTES:
        raise HTTPException(413, f"File exceeds the {MAX_UPLOAD_BYTES // (1024 * 1024)} MB limit")
    try:
        activity = import_activity(data, file.filename or "")
    except FormatError as exc:
        raise HTTPException(400, str(exc)) from exc
    created = ctx.repo.get_activity(activity.id, include_track=False) is None
    ctx.repo.upsert_activity(activity)
    return activity, created


@router.post("/import")
def import_file(file: UploadFile, response: Response, ctx: AppContext = Ctx):
    activity, created = store_upload(ctx, file)
    response.status_code = 201 if created else 200
    return {"created": created, "activity": activity_out(activity)}


def _bearer_token_ok(request: Request, expected: str) -> bool:
    scheme, _, given = request.headers.get("authorization", "").partition(" ")
    return scheme.lower() == "bearer" and bool(given.strip()) and same_text(given.strip(), expected)


def _phone_token_ok(request: Request, expected: str) -> bool:
    # Shared bearer check: phone push and the sync relay (M2 PR-B) both gate on
    # OPENCONNECT_PHONE_TOKEN, with identical 404-off / 401-on-error behaviour.
    return _bearer_token_ok(request, expected)


async def _limited_body(request: Request, limit: int) -> bytes:
    declared = request.headers.get("content-length")
    if declared and declared.isdigit() and int(declared) > limit:
        raise HTTPException(413, f"Body exceeds the {limit // (1024 * 1024)} MB limit")
    chunks: list[bytes] = []
    size = 0
    async for chunk in request.stream():
        size += len(chunk)
        if size > limit:
            raise HTTPException(413, f"Body exceeds the {limit // (1024 * 1024)} MB limit")
        chunks.append(chunk)
    return b"".join(chunks)


@router.post("/phone/push")
async def phone_push(request: Request, ctx: AppContext = Ctx):
    """v1.31.0 (J3): the phone sends its new activities, days and nights in the open format.

    Off (404) until ``OPENCONNECT_PHONE_TOKEN`` is set; then only a request with
    ``Authorization: Bearer <that token>`` is read. The body may be gzip-compressed.
    """
    expected = ctx.settings.phone_token
    if not expected:
        raise HTTPException(404, "Not Found")
    if not _phone_token_ok(request, expected):
        raise HTTPException(401, "Invalid phone token", headers={"WWW-Authenticate": "Bearer"})
    raw = await _limited_body(request, MAX_BODY_BYTES)
    try:
        report = await run_in_threadpool(
            push, raw, request.headers.get("content-encoding"), ctx.repo
        )
    except PushTooLarge as exc:
        raise HTTPException(413, str(exc)) from exc
    except OpenFormatError as exc:
        raise HTTPException(400, str(exc)) from exc
    return report.as_dict()


# ------------------------------------------------------------------------- sync relay (M2 PR-B)
#
# The relay stores opaque OCSYNC envelopes and OCSLOT slots only: it verifies
# sender signatures and epoch rules, but never opens a payload. Auth is the
# existing phone-token pattern (404 while OPENCONNECT_PHONE_TOKEN is unset,
# 401 + WWW-Authenticate: Bearer otherwise), ahead of every other check. The
# workspace is the required X-Workspace-Id header (32 hex chars); there is no
# workspace authorisation beyond the bearer token (single-user server).


def _require_sync_token(request: Request, ctx: AppContext) -> None:
    expected = ctx.settings.phone_token
    if not expected:
        raise HTTPException(404, "Not Found")
    if not _bearer_token_ok(request, expected):
        raise HTTPException(401, "Invalid phone token", headers={"WWW-Authenticate": "Bearer"})


def _sync_workspace(request: Request) -> str:
    try:
        return validate_workspace_id(request.headers.get("x-workspace-id"))
    except RelayError as exc:
        raise HTTPException(exc.status_code, exc.detail) from exc


def _relay_http(exc: RelayError) -> HTTPException:
    return HTTPException(exc.status_code, exc.detail)


def _sync_query_int(request: Request, name: str, default: int) -> int:
    raw = request.query_params.get(name)
    if raw is None:
        return default
    try:
        return int(raw)
    except ValueError as exc:
        raise HTTPException(422, f"{name} must be an integer") from exc


@router.post("/sync/envelopes")
async def sync_post_envelope(request: Request, response: Response, ctx: AppContext = Ctx):
    _require_sync_token(request, ctx)
    workspace_id = _sync_workspace(request)
    raw = await _limited_body(request, SYNC_MAX_BODY_BYTES)
    try:
        outcome = await run_in_threadpool(
            accept_envelope, ctx.repo, workspace_id, raw, ctx.clock().isoformat()
        )
    except RelayError as exc:
        raise _relay_http(exc) from exc
    if outcome.duplicate:
        # A retry after a timeout must feel like success, not a conflict.
        return {"duplicate": True, "seq": outcome.seq}
    response.status_code = 201
    return {"seq": outcome.seq}


@router.get("/sync/envelopes")
def sync_get_envelopes(request: Request, ctx: AppContext = Ctx):
    _require_sync_token(request, ctx)
    workspace_id = _sync_workspace(request)
    after = _sync_query_int(request, "after", 0)
    if after < 0:
        raise HTTPException(422, "after must be at least 0")
    limit = _sync_query_int(request, "limit", 100)
    if limit < 1 or limit > SYNC_MAX_PULL_LIMIT:
        raise HTTPException(422, f"limit must be between 1 and {SYNC_MAX_PULL_LIMIT}")
    rows = ctx.repo.list_sync_envelopes(workspace_id, after, limit)
    items = [
        {
            "seq": row["seq"],
            "epoch": row["epoch"],
            "sender_id": row["sender_id"],
            "message_id": row["message_id"],
            "envelope_b64": base64.b64encode(row["envelope"]).decode("ascii"),
        }
        for row in rows
    ]
    return {"items": items, "next_after": items[-1]["seq"] if items else after}


@router.put("/sync/senders")
async def sync_put_sender(request: Request, response: Response, ctx: AppContext = Ctx):
    _require_sync_token(request, ctx)
    workspace_id = _sync_workspace(request)
    raw = await _limited_body(request, SYNC_MAX_BODY_BYTES)
    try:
        payload = json.loads(raw)
    except ValueError as exc:
        raise HTTPException(422, "sender registration must be valid JSON") from exc
    try:
        sender_id, pubkey = validate_sender_registration(payload)
    except RelayError as exc:
        raise _relay_http(exc) from exc
    outcome = await run_in_threadpool(
        ctx.repo.register_sync_sender, workspace_id, sender_id, pubkey
    )
    if outcome == "different":
        raise HTTPException(409, "sender_id is already registered with another pubkey")
    response.status_code = 201 if outcome == "created" else 200
    return {
        "sender_id": sender_id,
        "pubkey_b64": base64.b64encode(pubkey).decode("ascii"),
    }


@router.put("/sync/slots")
async def sync_put_slot(request: Request, response: Response, ctx: AppContext = Ctx):
    _require_sync_token(request, ctx)
    workspace_id = _sync_workspace(request)
    raw = await _limited_body(request, SYNC_MAX_BODY_BYTES)
    try:
        parsed, outcome = await run_in_threadpool(accept_slot, ctx.repo, workspace_id, raw)
    except RelayError as exc:
        raise _relay_http(exc) from exc
    if outcome == "different":
        raise HTTPException(409, "a different slot already exists for this recipient and epoch")
    response.status_code = 201 if outcome == "created" else 200
    return {"recipient_id": parsed.recipient_id.hex(), "epoch": parsed.epoch}


@router.get("/sync/slots")
def sync_get_slots(request: Request, ctx: AppContext = Ctx):
    _require_sync_token(request, ctx)
    workspace_id = _sync_workspace(request)
    if "epoch" not in request.query_params:
        raise HTTPException(422, "epoch query parameter is required")
    epoch = _sync_query_int(request, "epoch", 0)
    if epoch < 1:
        raise HTTPException(422, "epoch must be at least 1")
    rows = ctx.repo.list_sync_slots(workspace_id, epoch)
    return {
        "items": [
            {
                "recipient_id": row["recipient_id"],
                "epoch": row["epoch"],
                "slot_b64": base64.b64encode(row["slot"]).decode("ascii"),
            }
            for row in rows
        ]
    }


@router.get("/health/daily")
def health_daily(start: date, end: date, ctx: AppContext = Ctx):
    start, end = date_range(start, end)
    return [d.model_dump(mode="json") for d in ctx.repo.list_daily(start, end)]


@router.get("/health/sleep")
def health_sleep(start: date, end: date, ctx: AppContext = Ctx):
    start, end = date_range(start, end)
    return [s.model_dump(mode="json") for s in ctx.repo.list_sleep(start, end)]


def vitals_out(d: DailySummary) -> dict:
    """The night-time vitals that live on a daily summary, in one compact shape."""
    return {
        "date": d.date.isoformat(),
        "hrv_last_night_ms": d.hrv_last_night_ms,
        "hrv_weekly_avg_ms": d.hrv_weekly_avg_ms,
        "hrv_status": d.hrv_status,
        "spo2_avg_pct": d.spo2_avg_pct,
        "spo2_min_pct": d.spo2_min_pct,
        "respiration_avg_brpm": d.respiration_avg_brpm,
        "respiration_min_brpm": d.respiration_min_brpm,
        "respiration_max_brpm": d.respiration_max_brpm,
        "systolic_bp": d.systolic_bp,
        "diastolic_bp": d.diastolic_bp,
        "skin_temp_c": d.skin_temp_c,
        "vo2max": d.vo2max,
        "fitness_age": d.fitness_age,
    }


@router.get("/health/vitals")
def health_vitals(start: date, end: date, ctx: AppContext = Ctx):
    start, end = date_range(start, end)
    return [vitals_out(d) for d in ctx.repo.list_daily(start, end) if d.has_vitals]


@router.get("/health/body-composition")
def health_body_composition(start: date, end: date, ctx: AppContext = Ctx):
    start, end = date_range(start, end)
    return [b.model_dump(mode="json") for b in ctx.repo.list_body_compositions(start, end)]


@router.get("/health/series")
def health_series(day: date, ctx: AppContext = Ctx):
    return ctx.repo.get_series(day)


@router.get("/dashboard/weekly")
def dashboard_weekly(week: date | None = None, ctx: AppContext = Ctx):
    return ctx.dashboard.weekly_summary(week or ctx.clock().date()).model_dump(mode="json")


@router.get("/dashboard/overview")
def dashboard_overview(ctx: AppContext = Ctx):
    ov = ctx.dashboard.overview()
    return {
        "today": ov["today"].model_dump(mode="json") if ov["today"] else None,
        "this_week": ov["this_week"].model_dump(mode="json"),
        "last7": ov["last7"],
        "previous7": ov["previous7"],
        "steps_change_pct": ov["steps_change_pct"],
        "trend": [{**row, "date": row["date"].isoformat()} for row in ov["trend"]],
        "recent_activities": [activity_out(a) for a in ov["recent_activities"]],
    }


@router.get("/records")
def records(ctx: AppContext = Ctx):
    return _jsonable(personal_records(ctx.repo))


@router.get("/records/best-efforts")
def records_best_efforts(sport: Sport = Sport.RUNNING, ctx: AppContext = Ctx):
    return best_efforts(ctx.repo, sport)


@router.get("/achievements")
def achievements(ctx: AppContext = Ctx):
    return _jsonable(compute_achievements(ctx.repo))


@router.get("/devices")
def devices(ctx: AppContext = Ctx):
    return ctx.repo.list_devices()


def _jsonable(value):
    if isinstance(value, dict):
        return {k: _jsonable(v) for k, v in value.items()}
    if isinstance(value, list):
        return [_jsonable(v) for v in value]
    if isinstance(value, date | datetime):
        return value.isoformat()
    return value


# ------------------------------------------------------------------------- sync and Garmin


def run_sync(ctx: AppContext, days_back: int | None = None) -> dict:
    if ctx.oauth is not None and not ctx.oauth.is_connected():
        raise HTTPException(409, "Garmin is not connected yet; connect first via /settings")
    try:
        result = ctx.sync.sync(days_back=days_back)
    except GarminRateLimitError as exc:
        headers = {"Retry-After": str(exc.retry_after)} if exc.retry_after else None
        raise HTTPException(429, str(exc), headers=headers) from exc
    except (GarminAPIError, GarminAuthError) as exc:
        raise HTTPException(502, str(exc)) from exc
    return {
        "start": result.start.isoformat(),
        "end": result.end.isoformat(),
        "activities": result.ingest.activities,
        "dailies": result.ingest.dailies,
        "sleeps": result.ingest.sleeps,
        "hrv": result.ingest.hrv,
        "respiration": result.ingest.respiration,
        "pulseox": result.ingest.pulseox,
        "body_comps": result.ingest.body_comps,
        "extra_metrics": result.ingest.extra_metrics,
        "errors": result.ingest.errors,
        "skipped": getattr(ctx.source, "skipped", {}),
    }


@router.post("/sync")
def sync(days_back: int | None = Query(None, ge=1, le=365), ctx: AppContext = Ctx):
    return run_sync(ctx, days_back)


@router.get("/garmin/status")
def garmin_status(ctx: AppContext = Ctx):
    return {"mode": ctx.mode, "connected": ctx.garmin_connected}


@router.get("/garmin/connect")
def garmin_connect(ctx: AppContext = Ctx):
    if ctx.oauth is None:
        if ctx.mode == "personal":
            raise HTTPException(
                409, "Personal mode uses GARMIN_PERSONAL_KEY; there is no connect flow"
            )
        raise HTTPException(
            409, "Running in mock mode; set OPENCONNECT_GARMIN_MODE=live to connect"
        )
    url, _state = ctx.oauth.start()
    return RedirectResponse(url, status_code=307)


@router.get("/garmin/callback")
def garmin_callback(
    code: str | None = None,
    state: str | None = None,
    error: str | None = None,
    ctx: AppContext = Ctx,
):
    if ctx.oauth is None:
        raise HTTPException(409, "Running in mock mode")
    if error:
        raise HTTPException(400, f"Garmin returned an error: {error}")
    if not code or not state:
        raise HTTPException(400, "Missing code or state")
    try:
        ctx.oauth.complete(code, state)
    except GarminAuthError as exc:
        raise HTTPException(400, str(exc)) from exc
    return RedirectResponse("/settings?connected=1", status_code=303)


@router.post("/garmin/disconnect", status_code=204)
def garmin_disconnect(ctx: AppContext = Ctx):
    if ctx.oauth is not None:
        ctx.oauth.disconnect()
    return Response(status_code=204)


@router.post("/garmin/backfill")
def garmin_backfill(kind: str, days_back: int = Query(30, ge=1, le=365), ctx: AppContext = Ctx):
    if kind not in KINDS:
        raise HTTPException(422, f"Unknown data type {kind!r}; use one of {', '.join(KINDS)}")
    method = getattr(ctx.source, "request_backfill", None)
    if method is None:
        raise HTTPException(409, "Backfill is only available in live Garmin mode")
    end = ctx.clock()
    try:
        count = method(kind, end - timedelta(days=days_back), end)
    except GarminRateLimitError as exc:
        raise HTTPException(429, str(exc)) from exc
    except GarminAPIError as exc:
        raise HTTPException(502, str(exc)) from exc
    return {"kind": kind, "requests": count}


async def _follow_callback(url: str, repo, hosts: tuple[str, ...]) -> IngestResult:
    """Fetch one Ping/Pull callback, but only from Garmin over HTTPS."""
    parsed = urlparse(url)
    if parsed.scheme != "https" or (parsed.hostname or "").lower() not in hosts:
        raise ValueError("callback host not allowed")
    async with httpx.AsyncClient(timeout=10.0, follow_redirects=False) as client:
        response = await client.get(url)
    if response.status_code != 200:
        raise ValueError(f"HTTP {response.status_code}")
    if len(response.content) > MAX_CALLBACK_BYTES:
        raise ValueError("callback response too large")
    body = response.json()
    if not isinstance(body, dict):
        raise ValueError("callback response is not a JSON object")
    return await run_in_threadpool(ingest_payload, repo, body)


@router.post("/garmin/webhook")
async def garmin_webhook(request: Request, token: str | None = None, ctx: AppContext = Ctx):
    expected = ctx.settings.webhook_token
    if expected and not (token and hmac.compare_digest(token.encode(), expected.encode())):
        raise HTTPException(401, "Invalid webhook token")
    try:
        payload = await request.json()
    except ValueError as exc:
        raise HTTPException(400, "Body is not valid JSON") from exc
    if not isinstance(payload, dict):
        raise HTTPException(400, "Expected a JSON object keyed by data type")

    # Ping/Pull notifications only carry a callbackURL, not data; they are counted, not ingested.
    pings, data, callbacks = 0, {}, []
    for kind, items in payload.items():
        if not isinstance(items, list):
            continue
        real = [i for i in items if isinstance(i, dict) and "callbackURL" not in i]
        callbacks.extend(
            (kind, i["callbackURL"]) for i in items if isinstance(i, dict) and i.get("callbackURL")
        )
        pings += len(items) - len(real)
        data[kind] = real
    result = await run_in_threadpool(ingest_payload, ctx.repo, data)
    followed, callback_errors = 0, []
    for kind, url in callbacks:
        try:
            result += await _follow_callback(url, ctx.repo, ctx.settings.callback_hosts)
            followed += 1
        except Exception as exc:  # a bad callback must not fail the whole webhook
            callback_errors.append(f"{kind}: {exc}")
    return {
        "ingested": {
            "activities": result.activities,
            "dailies": result.dailies,
            "sleeps": result.sleeps,
            "hrv": result.hrv,
            "respiration": result.respiration,
            "pulseox": result.pulseox,
            "body_comps": result.body_comps,
            "extra_metrics": result.extra_metrics,
        },
        "ping_notifications": pings,
        "callbacks_followed": followed,
        "callback_errors": callback_errors,
        "errors": result.errors,
    }


# ------------------------------------------------------------------------- reports


def report_errors(fn):
    try:
        return fn()
    except LookupError as exc:
        raise HTTPException(404, str(exc)) from exc
    except ReportError as exc:
        raise HTTPException(502, str(exc)) from exc


@router.post("/reports/activity/{activity_id}")
def create_activity_report(activity_id: str, force: bool = False, ctx: AppContext = Ctx):
    return report_out(report_errors(lambda: ctx.reports.activity_report(activity_id, force)))


@router.get("/reports/activity/{activity_id}")
def get_activity_report(activity_id: str, ctx: AppContext = Ctx):
    report = ctx.repo.get_report("activity", activity_id)
    if report is None:
        raise HTTPException(404, "No report generated yet")
    return report_out(report)


@router.post("/reports/weekly")
def create_weekly_report(week: date | None = None, force: bool = False, ctx: AppContext = Ctx):
    day = week or ctx.clock().date()
    return report_out(report_errors(lambda: ctx.reports.weekly_report(day, force)))


@router.get("/reports/weekly")
def get_weekly_report(week: date | None = None, ctx: AppContext = Ctx):
    from openconnect.services.dashboard import week_start

    monday = week_start(week or ctx.clock().date())
    report = ctx.repo.get_report("weekly", monday.isoformat())
    if report is None:
        raise HTTPException(404, "No report generated yet")
    return report_out(report)
