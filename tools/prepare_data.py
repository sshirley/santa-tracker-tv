#!/usr/bin/env python3
"""Builds the two data files the app ships with.

  route.tsv  Santa's stops, trimmed from Google's Santa Tracker route file.
  land.txt   World land outlines from Natural Earth (public domain).

Usage: python3 tools/prepare_data.py ROUTE_JSON LAND_GEOJSON OUT_DIR

ROUTE_JSON is Google's santa_en.json, as linked from the open-source
santa-tracker-web project (prod/src/remote-config-defaults.js):
https://firebasestorage.googleapis.com/v0/b/santa-tracker-firebase.appspot.com/o/route%2Fsanta_en.json?alt=media
LAND_GEOJSON is ne_110m_land.geojson from
https://github.com/nvkelso/natural-earth-vector/tree/master/geojson
"""
import json
import sys


def customize(rows):
    """Local changes to Google's route.

    Ireland is visited Douglas -> Belfast -> Dublin -> Kilkenny -> Shannon, so Santa
    can stop in Kilkenny on the way across. The four Irish stops keep the same overall
    time window (Douglas departs at 56340 s, Shannon arrives at 56640 s).
    """
    by_id = {r["id"]: r for r in rows}
    if "kilkenny" in by_id or not all(k in by_id for k in ("douglas", "belfast", "dublin", "shannon")):
        return rows
    kilkenny = {
        "id": "kilkenny", "city": "Kilkenny", "region": "Ireland",
        "lat": 52.65420, "lng": -7.24480, "tz": 0,
    }
    # New order and times (seconds after takeoff) for the Irish leg.
    leg = [("belfast", 56360, 56400), ("dublin", 56430, 56480), ("kilkenny", 56520, 56580)]
    out = []
    for r in rows:
        if r["id"] in ("belfast", "dublin"):
            continue  # re-added below in the new order
        if r["id"] == "shannon":
            prev_presents = out[-1]["presents"]
            step = (r["presents"] - prev_presents) / (len(leg) + 1)
            for n, (sid, arrive, depart) in enumerate(leg, start=1):
                stop = dict(by_id.get(sid, kilkenny))
                stop.update(arrive=arrive, depart=depart, presents=int(prev_presents + step * n))
                out.append(stop)
        out.append(r)
    return out


def main(route_path, land_path, out_dir):
    stops = json.load(open(route_path, encoding="utf-8"))["destinations"]
    takeoff = stops[0]["departure"]
    rows = []
    for i, s in enumerate(stops):
        arrive = (s["arrival"] - takeoff) // 1000
        depart = (s["departure"] - takeoff) // 1000
        if i == len(stops) - 1:
            depart = arrive  # the source file parks Santa at home until next year
        rows.append({
            "id": s["id"], "city": s["city"], "region": s["region"],
            "lat": s["location"]["lat"], "lng": s["location"]["lng"],
            "arrive": arrive, "depart": depart, "presents": s["presentsDelivered"],
            "tz": s.get("details", {}).get("timezone", 0),
        })
    rows = customize(rows)
    with open(f"{out_dir}/route.tsv", "w", encoding="utf-8") as out:
        out.write("# Santa's route, derived from Google's open-source Santa Tracker route data,\n")
        out.write("# with Kilkenny, Ireland added (see customize() in tools/prepare_data.py).\n")
        out.write("# Times are seconds after takeoff (Dec 24, 10:00 UTC).\n")
        out.write("# id\tcity\tregion\tlat\tlng\tarrive\tdepart\tpresents\ttz_offset_seconds\n")
        for r in rows:
            fields = [
                r["id"], r["city"], r["region"], f'{r["lat"]:.5f}', f'{r["lng"]:.5f}',
                str(r["arrive"]), str(r["depart"]), str(r["presents"]), str(r["tz"]),
            ]
            out.write("\t".join(f.replace("\t", " ") for f in fields) + "\n")

    land = json.load(open(land_path, encoding="utf-8"))
    with open(f"{out_dir}/land.txt", "w", encoding="utf-8") as out:
        out.write("# Land outlines from Natural Earth (public domain), one ring per line as lng,lat pairs.\n")
        for feature in land["features"]:
            geom = feature["geometry"]
            polys = [geom["coordinates"]] if geom["type"] == "Polygon" else geom["coordinates"]
            for poly in polys:
                ring = poly[0]  # outer ring only; 110m land has no meaningful holes
                out.write(" ".join(f"{p[0]:.2f},{p[1]:.2f}" for p in ring) + "\n")


if __name__ == "__main__":
    main(*sys.argv[1:4])
