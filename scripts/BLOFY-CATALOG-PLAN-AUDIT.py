#!/usr/bin/env python3
"""Read-only SQLite plan audit for a local, closed BLOFY QA catalog copy.

No row data, subscription URLs, titles, or database path are printed.
Never obtain or copy a customer's database for this tool.
"""
import argparse
import json
import sqlite3
from pathlib import Path

ARG = "CAST(? AS INTEGER)"
# Select the actual row payload (all columns) rather than artificially
# auditing an index-only query that the application does not execute.
QUERIES = [
    ("category_provider", f"SELECT * FROM item WHERE kind={ARG} AND grp={ARG} AND ord>{ARG} ORDER BY ord LIMIT 51", ("1","1","0"), "item_kgo", False),
    ("kind_provider", f"SELECT * FROM item WHERE +kind={ARG} AND rowid>{ARG} ORDER BY rowid LIMIT 51", ("1","0"), None, False),
    ("kind_title", f"SELECT * FROM item WHERE kind={ARG} AND rank_title IS NOT NULL AND rank_title>{ARG} ORDER BY rank_title LIMIT 51", ("1","0"), "item_rt", False),
    ("kind_new", f"SELECT * FROM item WHERE kind={ARG} AND rank_new IS NOT NULL AND rank_new>{ARG} ORDER BY rank_new LIMIT 51", ("1","0"), "item_rn", False),
    ("kind_year", f"SELECT * FROM item WHERE kind={ARG} AND rank_year IS NOT NULL AND rank_year>{ARG} ORDER BY rank_year LIMIT 51", ("1","0"), "item_ry", False),
    ("category_new", f"SELECT * FROM item WHERE kind={ARG} AND grp={ARG} AND +rank_new>{ARG} ORDER BY +rank_new LIMIT 51", ("1","1","0"), "item_kgo", True),
    ("item_id", "SELECT * FROM item WHERE id IN (?) ORDER BY rowid", ("qa-placeholder",), "item_id", False),
    ("episode", "SELECT pre, data FROM episodes WHERE series=?", ("1",), None, False),
]

def audit(db):
    output = []
    for name, sql, args, expected, sort_allowed in QUERIES:
        try:
            details = [row[3] for row in db.execute("EXPLAIN QUERY PLAN " + sql, args)]
            sort = any("TEMP B-TREE" in detail.upper() for detail in details)
            index_ok = expected is None or any(expected in detail for detail in details)
            # SQLite engine versions can choose equivalent plans; flag for
            # review instead of declaring the database corrupt.
            output.append({"query": name, "expected_index": expected,
                           "index_seen": index_ok, "temporary_sort": sort,
                           "status": "REVIEW" if not index_ok or (sort and not sort_allowed) else "OK"})
        except sqlite3.Error as exc:
            output.append({"query": name, "status": "UNAVAILABLE", "error_type": type(exc).__name__})
    return output

def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("database", type=Path, help="Closed local QA catalog database copy")
    a = p.parse_args()
    f = a.database.resolve()
    if not f.is_file():
        p.error("Database copy not found")
    if any(Path(str(f) + suffix).exists() for suffix in ("-wal","-shm","-journal")):
        p.error("Use a closed, consistent QA database copy without sidecars")
    with sqlite3.connect(f.as_uri() + "?mode=ro&immutable=1", uri=True) as db:
        db.execute("PRAGMA query_only=ON")
        tables = {row[0] for row in db.execute("SELECT name FROM sqlite_master WHERE type='table' AND name IN ('item','episodes','meta')")}
        if tables != {"item","episodes","meta"}:
            p.error("Not a recognized catalog schema")
        complete = db.execute("SELECT v FROM meta WHERE k='complete'").fetchone()
        if not complete or str(complete[0]) != "1":
            p.error("Incomplete catalog snapshot")
        print(json.dumps({"sqlite_version":sqlite3.sqlite_version,
                          "scope":"query-plan proxy, not measured latency",
                          "queries":audit(db)}, indent=2))

if __name__ == "__main__":
    main()
