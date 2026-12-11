"""Concurrency test: N NGOs try to claim the same food listing at the same instant.

Proves the SQL `UPDATE ... WHERE status = 'AVAILABLE'` lets exactly one claim win.
Standard library only:  python race_test.py [base_url] [ngos]
"""
import json
import sys
import threading
import urllib.error
import urllib.request

BASE = sys.argv[1] if len(sys.argv) > 1 else "http://localhost:8080"
NGOS = int(sys.argv[2]) if len(sys.argv) > 2 else 20


def post(path, body):
    req = urllib.request.Request(BASE + path, data=json.dumps(body).encode(),
                                 headers={"Content-Type": "application/json"}, method="POST")
    try:
        with urllib.request.urlopen(req, timeout=60) as r:
            return r.status, json.load(r)
    except urllib.error.HTTPError as e:
        return e.code, json.load(e)


status, listing = post("/api/listings", {
    "donorName": "Race Test Kitchen", "donorType": "RESTAURANT", "area": "Test Area",
    "title": "Race test meals", "category": "VEG", "meals": 10, "hoursValid": 1})
assert status == 201, listing
lid = listing["id"]

results = []
barrier = threading.Barrier(NGOS)


def claim(i):
    barrier.wait()  # release every thread at the same moment
    results.append(post(f"/api/listings/{lid}/claim", {"ngoName": f"NGO {i}", "phone": "9000000000"}))


threads = [threading.Thread(target=claim, args=(i,)) for i in range(NGOS)]
for t in threads:
    t.start()
for t in threads:
    t.join()

wins = [b for s, b in results if s == 200]
conflicts = sum(1 for s, _ in results if s == 409)
print(f"listing {lid}: {NGOS} simultaneous claims -> {len(wins)} won, {conflicts} got 409 Conflict")
print(f"winner: {wins[0]['ngoName'] if wins else None}")
assert len(wins) == 1 and conflicts == NGOS - 1, "race condition!"
print("PASS: exactly one NGO won the listing")
