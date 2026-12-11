from __future__ import annotations

import argparse
import csv
from pathlib import Path

from intercept.job import SOURCE_TABLES, build_target, catalogue_tables, rows_csv
from intercept.model import to_csv

DEMO = "_demodata/applications"
STAGING = f"{DEMO}/intercept_staging"
PROFILE = "Intercept"


def read_staging(folder):
    staging = {}
    for table in SOURCE_TABLES:
        with open(Path(folder) / f"{table}.csv", newline="", encoding="utf-8") as f:
            staging[table] = list(csv.DictReader(f))
    return staging


def write(path, text):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(text, encoding="utf-8", newline="")


def generate(data, out):
    data, out = Path(data), Path(out)
    staging = read_staging(data / STAGING)
    model, built, tables = build_target(staging)
    tagged = [{**row, "profiles": PROFILE} for row in model.rows]
    write(out / "_models/specific/Intercept.csv", to_csv(tagged))
    for name, rows in model.terms.items():
        if rows:
            write(out / "_ontologies" / f"{name}.csv", rows_csv(rows))
    for name, rows in built.rows.items():
        if rows:
            write(out / DEMO / "intercept" / f"{name}.csv", rows_csv(rows))
    for name, rows in catalogue_tables(staging, model)[0].items():
        write(out / DEMO / "intercept_catalogue" / f"{name}.csv", rows_csv(rows))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(prog="intercept.profiles")
    parser.add_argument("data", nargs="?", default="data")
    args = parser.parse_args()
    generate(args.data, args.data)
