"""
Fetches your live EPUB Sync Reader data from your private GitHub Gist
and exports clean CSV tables (books_summary.csv, reading_sessions.csv)
ready for Python / Pandas / SQL / Power BI analysis.

Zero external packages required (uses Python standard library only).
"""
import csv
import datetime as dt
import json
import pathlib
import urllib.request

ROOT = pathlib.Path(__file__).resolve().parent.parent
CONFIG_FILE = ROOT / "local.sync.json"
OUT_DIR = ROOT / "analytics_exports"


def main() -> None:
    if not CONFIG_FILE.exists():
        raise FileNotFoundError(f"Missing {CONFIG_FILE}")

    cfg = json.loads(CONFIG_FILE.read_text(encoding="utf-8-sig"))
    gist_id = cfg["gistId"].strip()
    token = cfg["token"].strip()

    req = urllib.request.Request(
        f"https://api.github.com/gists/{gist_id}",
        headers={
            "Accept": "application/vnd.github+json",
            "Authorization": f"Bearer {token}",
            "X-GitHub-Api-Version": "2022-11-28",
            "User-Agent": "epub-sync-analytics-export",
        },
    )
    with urllib.request.urlopen(req, timeout=20) as resp:
        gist_data = json.loads(resp.read().decode("utf-8"))

    file_obj = gist_data["files"]["epub_sync_bundle.json"]
    if file_obj.get("truncated") and file_obj.get("raw_url"):
        raw_req = urllib.request.Request(
            file_obj["raw_url"],
            headers={
                "Authorization": f"Bearer {token}",
                "User-Agent": "epub-sync-analytics-export",
            },
        )
        with urllib.request.urlopen(raw_req, timeout=20) as raw_resp:
            raw_bundle = raw_resp.read().decode("utf-8")
    else:
        raw_bundle = file_obj["content"]
    bundle = json.loads(raw_bundle)

    OUT_DIR.mkdir(exist_ok=True)
    books_by_hash = {b["bookHash"]: b for b in bundle.get("books", [])}
    pos_by_hash = {p["bookHash"]: p for p in bundle.get("positions", [])}

    books_csv = OUT_DIR / "books_summary.csv"
    with books_csv.open("w", newline="", encoding="utf-8") as f:
        writer = csv.writer(f)
        writer.writerow([
            "book_hash", "title", "author", "genres", "estimated_total_words",
            "progression_pct", "is_finished", "finished_year",
            "is_dnf", "rating", "rating_tags", "last_device"
        ])
        for b in bundle.get("books", []):
            pos = pos_by_hash.get(b["bookHash"], {})
            prog = round(float(pos.get("progression", 0.0)) * 100.0, 2)
            genres = "; ".join(b.get("genres") or [])
            rating_tags = "; ".join(b.get("ratingTags") or [])
            writer.writerow([
                b["bookHash"],
                b.get("title", ""),
                b.get("author", ""),
                genres,
                b.get("estimatedTotalWords", ""),
                prog,
                b.get("isFinished", False),
                b.get("finishedYear", ""),
                b.get("isDnf", False),
                b.get("rating", ""),
                rating_tags,
                pos.get("sourceDeviceLabel", ""),
            ])

    sessions_csv = OUT_DIR / "reading_sessions.csv"
    with sessions_csv.open("w", newline="", encoding="utf-8") as f:
        writer = csv.writer(f)
        writer.writerow([
            "session_id", "book_title", "author", "genres", "rating", "is_dnf",
            "device_label", "font_family", "started_utc", "active_minutes",
            "estimated_words", "start_pct", "end_pct"
        ])
        for s in bundle.get("sessions", []):
            b = books_by_hash.get(s["bookHash"], {})
            started_iso = dt.datetime.fromtimestamp(
                s["startedAtEpochMs"] / 1000.0, tz=dt.timezone.utc
            ).isoformat()
            active_mins = round(s["activeDurationMs"] / 60000.0, 2)
            genres = "; ".join(b.get("genres") or [])
            writer.writerow([
                s["sessionId"],
                b.get("title", s["bookHash"][:8]),
                b.get("author", ""),
                genres,
                b.get("rating", ""),
                b.get("isDnf", False),
                s.get("deviceLabel", ""),
                s.get("fontFamily", ""),
                started_iso,
                active_mins,
                s.get("estimatedWordsRead", ""),
                round(s["startProgression"] * 100.0, 2),
                round(s["endProgression"] * 100.0, 2),
            ])

    print(f"Exported {len(books_by_hash)} books -> {books_csv}")
    print(f"Exported {len(bundle.get('sessions', []))} sessions -> {sessions_csv}")


if __name__ == "__main__":
    main()
