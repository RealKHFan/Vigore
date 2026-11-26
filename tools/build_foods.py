#!/usr/bin/env python3
"""Builds app/src/main/assets/foods.db, Vigore's read-only food database, from the official downloads.

Sources (download them yourself, then pass the paths):
  BLS 4.0, Max Rubner-Institut, CC BY 4.0: https://blsdb.de/download -> BLS_4_0_Daten_2025_DE.xlsx
  USDA FoodData Central, public domain:     https://fdc.nal.usda.gov/download-datasets
    -> "SR Legacy" CSV folder and "Foundation Foods" CSV folder

Usage:
  python3 tools/build_foods.py BLS_4_0_Daten_2025_DE.xlsx <sr_legacy_csv_dir> <foundation_csv_dir> [out.db]

Needs openpyxl (pip install openpyxl). Every food gets one nutrient list per 100 g in the order of NUTRIENTS,
which must match the Nutrient enum in the app (new nutrients only ever go at the end).
Carbohydrates are counted the EU way: available carbohydrate, fibre separate.
"""
import csv
import os
import sqlite3
import sys
import unicodedata

# (key, unit, BLS code, BLS factor to Vigore's unit)
NUTRIENTS = [
    ("energy", "kcal", "ENERCC", 1), ("protein", "g", "PROT625", 1), ("carbs", "g", "CHO", 1),
    ("sugars", "g", "SUGAR", 1), ("fibre", "g", "FIBT", 1), ("fat", "g", "FAT", 1),
    ("saturated", "g", "FASAT", 1), ("monounsaturated", "g", "FAMS", 1), ("polyunsaturated", "g", "FAPU", 1),
    ("omega3", "g", "FAPUN3", 1), ("omega6", "g", "FAPUN6", 1), ("cholesterol", "mg", "CHORL", 1),
    ("alcohol", "g", "ALC", 1), ("sodium", "mg", "NA", 1), ("potassium", "mg", "K", 1),
    ("calcium", "mg", "CA", 1), ("magnesium", "mg", "MG", 1), ("phosphorus", "mg", "P", 1),
    ("iron", "mg", "FE", 1), ("zinc", "mg", "ZN", 1), ("iodine", "µg", "ID", 1),
    ("copper", "mg", "CU", 0.001), ("manganese", "mg", "MN", 0.001), ("selenium", "µg", None, 1),
    ("vitamin_a", "µg", "VITAA", 1), ("vitamin_d", "µg", "VITD", 1), ("vitamin_e", "mg", "VITE", 1),
    ("vitamin_k", "µg", "VITK", 1), ("thiamin", "mg", "THIA", 1), ("riboflavin", "mg", "RIBF", 1),
    # BLS gives niacin equivalents (what D-A-CH uses); USDA only preformed niacin, so USDA foods read a bit low.
    ("niacin", "mg", "NIAEQ", 1), ("pantothenic_acid", "mg", "PANTAC", 1), ("vitamin_b6", "mg", "VITB6", 0.001),
    ("biotin", "µg", "BIOT", 1), ("folate", "µg", "FOL", 1), ("vitamin_b12", "µg", "VITB12", 1),
    ("vitamin_c", "mg", "VITC", 1),
]
KEYS = [n[0] for n in NUTRIENTS]

# USDA nutrient ids per Vigore key, first one present wins. Units already match (g, mg, µg as above).
USDA = {
    "energy": [1008, 2048, 2047], "protein": [1003], "sugars": [2000, 1063], "fibre": [1079, 2033],
    "fat": [1004, 1085], "saturated": [1258], "monounsaturated": [1292], "polyunsaturated": [1293],
    "cholesterol": [1253], "alcohol": [1018], "sodium": [1093], "potassium": [1092], "calcium": [1087],
    "magnesium": [1090], "phosphorus": [1091], "iron": [1089], "zinc": [1095], "iodine": [1100],
    "copper": [1098], "manganese": [1101], "selenium": [1103], "vitamin_a": [1106], "vitamin_d": [1114],
    "vitamin_e": [1109], "vitamin_k": [1185], "thiamin": [1165], "riboflavin": [1166], "niacin": [1167],
    "pantothenic_acid": [1170], "vitamin_b6": [1175], "biotin": [1176], "folate": [1190],
    "vitamin_b12": [1178], "vitamin_c": [1162],
}
CARBS_BY_DIFFERENCE, CARBS_BY_SUMMATION = 1005, 1050  # by difference includes fibre, by summation doesn't
OMEGA3 = [[1404, 1270], [1278], [1280], [1272]]  # ALA (or all 18:3), EPA, DPA, DHA
OMEGA6 = [[1316, 1269], [1321], [1313], [1406]]  # linoleic (or all 18:2), GLA, 20:2, arachidonic
TRACE = {"TR", "<LOD", "<LOQ", "<LOD or <LOQ"}  # below detection: counted as 0
SCHEMA_VERSION = "1"


def norm(text):
    """Lowercase, accents and umlauts stripped, ß as ss, only letters and digits. Must match Foods.norm in the app."""
    text = unicodedata.normalize("NFD", text.replace("ß", "ss").replace("ẞ", "ss")).lower()
    # Letters and decimal digits, as Kotlin's isLetterOrDigit (Python's isalnum also keeps "½" and "²").
    return "".join(c for c in text if unicodedata.category(c)[0] == "L" or unicodedata.category(c) == "Nd")


def search_key(name_de, name_en):
    return f"{norm(name_de or '')}|{norm(name_en)}"


def sane(n):
    """Rejects rows that can't be real food per 100 g (a typo in the source)."""
    e = n["energy"]
    if e is None or not 0 <= e <= 950:
        return False
    macros = [n[k] or 0 for k in ("protein", "carbs", "fat", "fibre", "alcohol")]
    return all(0 <= v <= 100 for v in macros) and sum(macros) <= 110 and all(v is None or v >= 0 for v in n.values())


def encode(n):
    return ",".join("" if n[k] is None else f"{round(n[k], 4):g}" for k in KEYS)


def bls_value(v):
    if isinstance(v, (int, float)):
        return float(v)
    if isinstance(v, str) and v.strip() in TRACE:
        return 0.0
    return None  # "-" (not analysed), empty or a text note


def read_bls(path):
    import openpyxl
    rows = openpyxl.load_workbook(path, read_only=True).active.iter_rows(values_only=True)
    head = list(next(rows))
    col = {h.split(" ")[0]: i for i, h in enumerate(head) if h and "[" in h}  # "ENERCC Energie ... [kcal/100g]"
    missing = [c for _, _, c, _ in NUTRIENTS if c and c not in col]
    if missing or head[:3] != ["BLS Code", "Lebensmittelbezeichnung", "Food name"]:
        sys.exit(f"Unexpected BLS layout, missing {missing}")
    for r in rows:
        if not r[0]:
            continue
        n = {}
        for key, _, code, factor in NUTRIENTS:
            v = bls_value(r[col[code]]) if code else None
            n[key] = None if v is None else v * factor
        yield f"bls:{r[0]}", r[1].strip(), r[2].strip(), n


def read_usda(folder, data_type):
    with open(os.path.join(folder, "food.csv"), newline="", encoding="utf-8") as f:
        names = {r["fdc_id"]: r["description"].strip() for r in csv.DictReader(f) if r["data_type"] == data_type}
    amounts = {}
    with open(os.path.join(folder, "food_nutrient.csv"), newline="", encoding="utf-8") as f:
        for r in csv.DictReader(f):
            if r["fdc_id"] in names and r["amount"] != "":
                amounts.setdefault(r["fdc_id"], {})[int(r["nutrient_id"])] = float(r["amount"])

    def first(a, ids):
        return next((a[i] for i in ids if i in a), None)

    def total(a, parts):
        found = [first(a, ids) for ids in parts]
        return None if found[0] is None else sum(v for v in found if v is not None)

    for fdc_id, name in names.items():
        a = amounts.get(fdc_id, {})
        n = {k: first(a, ids) for k, ids in USDA.items()}
        if CARBS_BY_DIFFERENCE in a:
            n["carbs"] = max(0.0, a[CARBS_BY_DIFFERENCE] - (n["fibre"] or 0))
        else:
            n["carbs"] = a.get(CARBS_BY_SUMMATION)
        n["omega3"], n["omega6"] = total(a, OMEGA3), total(a, OMEGA6)
        if n["energy"] is None and None not in (n["protein"], n["carbs"], n["fat"]):
            n["energy"] = 4 * n["protein"] + 4 * n["carbs"] + 9 * n["fat"] + 7 * (n["alcohol"] or 0) + 2 * (n["fibre"] or 0)
        yield f"usda:{fdc_id}", None, name, {k: n[k] for k in KEYS}


def main(bls_xlsx, sr_dir, foundation_dir, out):
    if os.path.exists(out):
        os.remove(out)
    db = sqlite3.connect(out)
    db.executescript("""
        CREATE TABLE food(id INTEGER PRIMARY KEY, ref TEXT NOT NULL UNIQUE, name_de TEXT, name_en TEXT NOT NULL,
                          k TEXT NOT NULL, n TEXT NOT NULL);
        CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT NOT NULL);
    """)
    counts, rejected = {}, {}
    sources = [("bls", read_bls(bls_xlsx)), ("usda_sr", read_usda(sr_dir, "sr_legacy_food")),
               ("usda_foundation", read_usda(foundation_dir, "foundation_food"))]
    for source, rows in sources:
        for ref, name_de, name_en, n in rows:
            if not sane(n):
                rejected[source] = rejected.get(source, 0) + 1
                continue
            db.execute("INSERT INTO food(ref, name_de, name_en, k, n) VALUES (?,?,?,?,?)",
                       (ref, name_de, name_en, search_key(name_de, name_en), encode(n)))
            counts[source] = counts.get(source, 0) + 1
    meta = {"schema": SCHEMA_VERSION, "nutrients": ",".join(KEYS),
            "sources": "BLS 4.0 (Max Rubner-Institut, CC BY 4.0); USDA FoodData Central SR Legacy 2018-04 and Foundation Foods (public domain)"}
    db.executemany("INSERT INTO meta VALUES (?,?)", meta.items())
    db.commit()
    db.execute("VACUUM")
    db.close()
    print("foods:", counts, "rejected:", rejected, "size: %.1f MB" % (os.path.getsize(out) / 1e6))


if __name__ == "__main__":
    if len(sys.argv) not in (4, 5):
        sys.exit(__doc__)
    main(*sys.argv[1:4], sys.argv[4] if len(sys.argv) == 5 else "app/src/main/assets/foods.db")
