#!/usr/bin/env python3
"""
Builds app/src/main/resources/skytag/airports.tsv from OurAirports' airports.csv (public domain,
https://ourairports.com/data/):

    python3 scripts/build-airports.py airports.csv

Each line: the code used in flight plans, the code people know, the city. US airports without an
ICAO code are listed under their FAA code (1N7).
"""
import csv, os, re, sys

OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "../app/src/main/resources/skytag/airports.tsv")
US = {"US", "PR", "VI", "GU", "AS", "MP"}
RANK = {"large_airport": 0, "medium_airport": 1, "small_airport": 2, "seaplane_base": 3}
rows = {}
with open(sys.argv[1], encoding="utf-8", newline="") as f:
    air = [r for r in csv.DictReader(f) if r["type"] in RANK]
for r in sorted(air, key=lambda r: RANK[r["type"]]):
    us = r["iso_country"] in US
    if not us and RANK[r["type"]] > 1 and not r["iata_code"] and r["scheduled_service"] != "yes":
        continue
    icao = next((c for c in (r["icao_code"], r["gps_code"], r["ident"]) if re.fullmatch(r"[A-Z]{4}", c)), "")
    codes = [icao] if icao else []
    if us and r["local_code"] and icao != "K" + r["local_code"]:
        codes.append(r["local_code"])          # filed as is; K + code is worked out by the app
    show = (r["local_code"] or r["iata_code"]) if us else r["iata_code"]
    city = re.split(r"\s*[(/,]", r["municipality"])[0].strip() or re.sub(r"\s+(International |Regional |Municipal )*Airport$", "", r["name"])
    for c in codes:
        if re.fullmatch(r"[A-Z0-9]{3,4}", c):
            rows.setdefault(c, (show or c, city.replace("\t", " ")))
with open(OUT, "w", encoding="utf-8", newline="\n") as f:
    f.writelines(f"{c}\t{s}\t{n}\n" for c, (s, n) in sorted(rows.items()))
print(len(rows), "codes,", os.path.getsize(OUT), "bytes")
