"""FoodBridge impact analytics.

Pulls live data from the FoodBridge REST API (Java/Spring Boot + SQL) and produces
an HTML impact report with KPIs, time-to-claim analysis and per-area waste-risk scores.

Standard library only:  python impact_report.py [base_url] [output.html]
"""
from __future__ import annotations

import html
import json
import statistics
import sys
import urllib.request
from collections import defaultdict
from datetime import datetime, timezone

DEFAULT_URL = "https://foodbridge-uheo.onrender.com"


def get(base: str, path: str):
    with urllib.request.urlopen(base.rstrip("/") + path, timeout=90) as r:
        return json.load(r)


def ts(s: str | None) -> datetime | None:
    return datetime.fromisoformat(s.replace("Z", "+00:00")) if s else None


def analyse(listings: list[dict]) -> dict:
    now = datetime.now(timezone.utc)
    claim_minutes, pickup_minutes = [], []
    areas = defaultdict(lambda: {"posted": 0, "rescued": 0, "expired": 0, "open": 0, "open_urgent": 0})

    for l in listings:
        a = areas[l["area"]]
        a["posted"] += l["meals"]
        created, claimed, picked = ts(l["createdAt"]), ts(l["claimedAt"]), ts(l["pickedUpAt"])
        if claimed:
            claim_minutes.append((claimed - created).total_seconds() / 60)
        if claimed and picked:
            pickup_minutes.append((picked - claimed).total_seconds() / 60)
        if l["status"] == "PICKED_UP":
            a["rescued"] += l["meals"]
        elif l["status"] == "EXPIRED":
            a["expired"] += l["meals"]
        elif l["status"] == "AVAILABLE":
            a["open"] += l["meals"]
            if (ts(l["expiresAt"]) - now).total_seconds() < 3600:
                a["open_urgent"] += l["meals"]

    # Waste-risk score (0-100): share of meals that expired historically, plus meals
    # still unclaimed right now, weighted up when they expire within the hour.
    risk = {}
    for area, a in areas.items():
        history = a["expired"] / max(1, a["rescued"] + a["expired"])
        pressure = min(1.0, (a["open"] + a["open_urgent"]) / max(1, a["posted"]))
        risk[area] = round(min(100, 100 * (0.6 * history + 0.4 * pressure)))

    rescued = sum(a["rescued"] for a in areas.values())
    expired = sum(a["expired"] for a in areas.values())
    return {
        "areas": dict(areas),
        "risk": dict(sorted(risk.items(), key=lambda kv: -kv[1])),
        "median_claim_min": round(statistics.median(claim_minutes)) if claim_minutes else None,
        "median_pickup_min": round(statistics.median(pickup_minutes)) if pickup_minutes else None,
        "rescue_rate": round(100 * rescued / max(1, rescued + expired), 1),
    }


def render(stats: dict, result: dict) -> str:
    t = stats["totals"]
    rows = "".join(
        f"<tr><td>{html.escape(area)}</td><td>{a['posted']}</td><td>{a['rescued']}</td>"
        f"<td>{a['expired']}</td><td>{a['open']}</td>"
        f"<td><div class='bar'><span style='width:{result['risk'][area]}%'></span></div>{result['risk'][area]}</td></tr>"
        for area, a in sorted(result["areas"].items(), key=lambda kv: -result["risk"][kv[0]])
    )
    top = next(iter(result["risk"]), "-")
    return f"""<!DOCTYPE html><html lang="en"><head><meta charset="utf-8">
<title>FoodBridge impact report</title><style>
body{{font-family:system-ui,sans-serif;max-width:860px;margin:2rem auto;padding:0 1rem;color:#1f2a24}}
.kpis{{display:grid;grid-template-columns:repeat(auto-fit,minmax(150px,1fr));gap:1rem}}
.kpi{{background:#e3f3e9;border-radius:12px;padding:1rem}}.kpi b{{display:block;font-size:1.8rem;color:#146b39}}
table{{width:100%;border-collapse:collapse;margin-top:1rem}}td,th{{padding:.5rem;border-bottom:1px solid #ddd;text-align:left}}
.bar{{display:inline-block;width:90px;height:10px;background:#eee;border-radius:5px;margin-right:.5rem;overflow:hidden}}
.bar span{{display:block;height:100%;background:#e8772e}}</style></head><body>
<h1>FoodBridge impact report</h1><p>Generated {datetime.now():%d %b %Y, %H:%M} from the live API.</p>
<div class="kpis">
<div class="kpi"><b>{t['mealsRescued']}</b>meals rescued</div>
<div class="kpi"><b>{result['rescue_rate']}%</b>rescue rate</div>
<div class="kpi"><b>{result['median_claim_min'] or '-'} min</b>median time to claim</div>
<div class="kpi"><b>{result['median_pickup_min'] or '-'} min</b>median claim to pickup</div>
<div class="kpi"><b>{t['co2SavedKg']:.0f} kg</b>CO₂e avoided</div></div>
<h2>Waste risk by area</h2>
<p>Highest risk: <b>{html.escape(top)}</b>. NGOs should prioritise volunteers here.</p>
<table><tr><th>Area</th><th>Posted</th><th>Rescued</th><th>Expired</th><th>Open now</th><th>Risk</th></tr>{rows}</table>
</body></html>"""


def main() -> None:
    base = sys.argv[1] if len(sys.argv) > 1 else DEFAULT_URL
    out = sys.argv[2] if len(sys.argv) > 2 else "impact_report.html"
    listings = get(base, "/api/listings")
    stats = get(base, "/api/stats")
    result = analyse(listings)
    with open(out, "w", encoding="utf-8") as f:
        f.write(render(stats, result))
    print(f"{len(listings)} listings analysed | rescue rate {result['rescue_rate']}% | "
          f"median time to claim {result['median_claim_min']} min | risk {result['risk']}")
    print(f"Report written to {out}")


if __name__ == "__main__":
    main()
