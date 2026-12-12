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


def main(route_path, land_path, out_dir):
    stops = json.load(open(route_path, encoding="utf-8"))["destinations"]
    takeoff = stops[0]["departure"]
    with open(f"{out_dir}/route.tsv", "w", encoding="utf-8") as out:
        out.write("# Santa's route, derived from Google's open-source Santa Tracker route data.\n")
        out.write("# Times are seconds after takeoff (Dec 24, 10:00 UTC).\n")
        out.write("# id\tcity\tregion\tlat\tlng\tarrive\tdepart\tpresents\ttz_offset_seconds\n")
        for i, s in enumerate(stops):
            arrive = (s["arrival"] - takeoff) // 1000
            depart = (s["departure"] - takeoff) // 1000
            if i == len(stops) - 1:
                depart = arrive  # the source file parks Santa at home until next year
            fields = [
                s["id"], s["city"], s["region"],
                f'{s["location"]["lat"]:.5f}', f'{s["location"]["lng"]:.5f}',
                str(arrive), str(depart), str(s["presentsDelivered"]),
                str(s.get("details", {}).get("timezone", 0)),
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
