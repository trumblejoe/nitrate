#!/usr/bin/env python3
"""
Nitrate's shared receiver database, kept in this repository (no service, no credentials):
a contribution is a GitHub issue opened from the "Receiver data" form (the Companion's dashboard
fills it in; the admin reads it and submits it), which .github/workflows/receivers.yml checks with
this script and keeps as one file on the `receivers` branch. The database (receivers.db, SQLite)
and a summary (summary.json) are rebuilt from every file onto the `receivers-db` branch, replaced
each time so its history stays one commit.

  receivers.py add <issue-body.md> <records-dir> <issue-number>   check a contribution, keep it
  receivers.py build <records-dir> <out-dir>                        receivers.db and summary.json

A record holds only these fields, every one checked: nothing about people, accounts, devices'
names, titles or servers gets in, whatever the issue says.
"""
import json
import os
import re
import sqlite3
import sys

FORMATS = {"ac3", "eac3", "eac3joc", "dts", "dtshd", "dtsuhd", "truehd", "mat"}
MAX_TEXT = 120
MAX_LINES = 40
FIELDS = {
    "Receiver": str, "Connection": str, "MaxChannels": (int, type(None)), "Claims": list, "Device": str,
    "App": str, "DecodedHere": list, "DtsCoreOnly": bool, "Plays": list, "Measured": list, "Checked": list,
}


class Refused(Exception):
    pass


def text(value, field):
    if not isinstance(value, str):
        raise Refused(f"{field} must be text")
    value = " ".join(value.split())
    if len(value) > MAX_TEXT:
        raise Refused(f"{field} is too long")
    return value


def lines(value, field):
    if not isinstance(value, list) or len(value) > MAX_LINES:
        raise Refused(f"{field} must be a list of at most {MAX_LINES}")
    out = []
    for line in value:
        if not isinstance(line, dict) or set(line) - {"Label", "Value"}:
            raise Refused(f"{field} holds only Label and Value")
        out.append({"Label": text(line.get("Label", ""), field), "Value": text(line.get("Value", ""), field)})
    return out


def formats(value, field):
    if not isinstance(value, list) or any(v not in FORMATS for v in value):
        raise Refused(f"{field} holds only sound formats ({', '.join(sorted(FORMATS))})")
    return sorted(set(value))


def check(record):
    """The record as kept, or Refused: only the known fields, each of the right kind and size."""
    if not isinstance(record, dict):
        raise Refused("A record is a JSON object")
    extra = set(record) - set(FIELDS)
    if extra:
        raise Refused("Unknown fields: " + ", ".join(sorted(extra)))
    receiver = text(record.get("Receiver", ""), "Receiver")
    if not receiver:
        raise Refused("Receiver is needed")
    channels = record.get("MaxChannels")
    if channels is not None and (not isinstance(channels, int) or isinstance(channels, bool) or not 1 <= channels <= 32):
        raise Refused("MaxChannels must be 1 to 32")
    if not isinstance(record.get("DtsCoreOnly", False), bool):
        raise Refused("DtsCoreOnly must be true or false")
    return {
        "Receiver": receiver,
        "Connection": text(record.get("Connection", ""), "Connection"),
        "MaxChannels": channels,
        "Claims": formats(record.get("Claims", []), "Claims"),
        "Device": text(record.get("Device", ""), "Device"),
        "App": text(record.get("App", ""), "App"),
        "DecodedHere": formats(record.get("DecodedHere", []), "DecodedHere"),
        "DtsCoreOnly": record.get("DtsCoreOnly", False),
        "Plays": lines(record.get("Plays", []), "Plays"),
        "Measured": lines(record.get("Measured", []), "Measured"),
        "Checked": lines(record.get("Checked", []), "Checked"),
    }


def from_issue(body):
    """The record in an issue form's body: the first JSON block (```json … ``` or a bare object)."""
    match = re.search(r"```(?:json)?\s*(\{.*?\})\s*```", body, re.S) or re.search(r"(\{.*\})", body, re.S)
    if not match:
        raise Refused("No record found: open the form from the Nitrate Companion's dashboard")
    try:
        return check(json.loads(match.group(1)))
    except json.JSONDecodeError as e:
        raise Refused(f"The record isn't valid JSON ({e.msg})") from e


def slug(name):
    return re.sub(r"[^a-z0-9]+", "-", name.lower()).strip("-") or "unnamed"


def add(body_path, records_dir, issue):
    with open(body_path, encoding="utf-8") as f:
        record = from_issue(f.read())
    folder = os.path.join(records_dir, slug(record["Receiver"]))
    os.makedirs(folder, exist_ok=True)
    path = os.path.join(folder, f"{int(issue)}.json")
    with open(path, "w", encoding="utf-8") as f:
        json.dump(record, f, indent=1, ensure_ascii=False, sort_keys=True)
        f.write("\n")
    return path, record


def records(records_dir):
    for root, _, files in os.walk(records_dir):
        for name in sorted(files):
            if name.endswith(".json"):
                with open(os.path.join(root, name), encoding="utf-8") as f:
                    # Checked again: a file edited by hand on the branch can't bring anything else in.
                    yield int(name[:-5]), check(json.load(f))


def build(records_dir, out_dir):
    os.makedirs(out_dir, exist_ok=True)
    db_path = os.path.join(out_dir, "receivers.db")
    if os.path.exists(db_path):
        os.remove(db_path)
    db = sqlite3.connect(db_path)
    db.executescript("""
        CREATE TABLE records(issue INTEGER PRIMARY KEY, receiver TEXT NOT NULL, connection TEXT, max_channels INTEGER,
            device TEXT, app TEXT, dts_core_only INTEGER NOT NULL, json TEXT NOT NULL);
        CREATE TABLE claims(issue INTEGER NOT NULL, format TEXT NOT NULL);
        CREATE TABLE decoded(issue INTEGER NOT NULL, codec TEXT NOT NULL);
        CREATE TABLE lines(issue INTEGER NOT NULL, kind TEXT NOT NULL, label TEXT NOT NULL, value TEXT NOT NULL);
        CREATE INDEX records_receiver ON records(receiver COLLATE NOCASE);
    """)
    summary = {}
    count = 0
    for issue, r in records(records_dir):
        count += 1
        db.execute("INSERT INTO records VALUES (?,?,?,?,?,?,?,?)", (issue, r["Receiver"], r["Connection"], r["MaxChannels"], r["Device"], r["App"], int(r["DtsCoreOnly"]), json.dumps(r, sort_keys=True)))
        db.executemany("INSERT INTO claims VALUES (?,?)", [(issue, c) for c in r["Claims"]])
        db.executemany("INSERT INTO decoded VALUES (?,?)", [(issue, c) for c in r["DecodedHere"]])
        for kind in ("Plays", "Measured", "Checked"):
            db.executemany("INSERT INTO lines VALUES (?,?,?,?)", [(issue, kind, l["Label"], l["Value"]) for l in r[kind]])
        # The summary the apps can read: per receiver, how many sent records, what it claims, what they decode.
        s = summary.setdefault(r["Receiver"].upper(), {"Receiver": r["Receiver"], "Records": 0, "Claims": {}, "DecodedHere": {}, "DtsCoreOnly": 0})
        s["Records"] += 1
        for c in r["Claims"]:
            s["Claims"][c] = s["Claims"].get(c, 0) + 1
        for c in r["DecodedHere"]:
            s["DecodedHere"][c] = s["DecodedHere"].get(c, 0) + 1
        s["DtsCoreOnly"] += int(r["DtsCoreOnly"])
    db.commit()
    db.close()
    with open(os.path.join(out_dir, "summary.json"), "w", encoding="utf-8") as f:
        json.dump({"Receivers": sorted(summary.values(), key=lambda s: s["Receiver"].upper())}, f, indent=1, ensure_ascii=False, sort_keys=True)
        f.write("\n")
    return count


if __name__ == "__main__":
    command, *args = sys.argv[1:] or [""]
    try:
        if command == "add" and len(args) == 3:
            path, record = add(*args)
            print(f"Added {record['Receiver']} ({record['Device'] or 'a device'}) as {path}")
        elif command == "build" and len(args) == 2:
            print(f"Built from {build(*args)} records")
        else:
            sys.exit(__doc__)
    except Refused as e:
        # The workflow shows this to whoever opened the issue.
        print(f"Not added: {e}", file=sys.stderr)
        sys.exit(2)
