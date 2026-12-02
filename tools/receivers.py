#!/usr/bin/env python3
"""
Nitrate's shared receiver database, kept in this repository (no service, no credentials):
a contribution is a GitHub issue opened from the "Receiver data" form (the Companion's dashboard
fills it in; the admin reads it and submits it), which .github/workflows/receivers.yml checks with
this script and keeps as one file on the `receivers` branch. The database (receivers.db, SQLite)
and a summary (summary.json) are rebuilt from every file onto the `receivers-db` branch, replaced
each time so its history stays one commit.

  receivers.py add <issue-body.md> <records-dir> <issue-number>   check a contribution, keep it
  receivers.py build <records-dir> <out-dir> [models.json]          receivers.db, summary.json, models.json

models.json is the list of models the apps offer: the starting list (tools/receiver-models.json)
with every model people shared added under its brand (by the HDMI name), or under "Other"; the
same for TVs ("Tvs").

A record names a receiver (its HDMI name), or for a TV box plugged straight into a TV, no receiver
and the box and the TV. An identical record already kept is refused.

A record holds only these fields, every one checked: nothing about people, accounts, devices'
names, titles or servers gets in, whatever the issue says.
"""
import itertools
import json
import os
import re
import sqlite3
import sys

FORMATS = {"ac3", "eac3", "eac3joc", "dts", "dtshd", "dtsuhd", "truehd", "mat"}
MAX_TEXT = 120
MAX_MODEL = 60
MAX_LINES = 40
FIELDS = {
    "Receiver": str, "Model": str, "Tv": str, "Connection": str, "MaxChannels": (int, type(None)), "Claims": list, "Device": str,
    "App": str, "DecodedHere": list, "DtsCoreOnly": bool, "Plays": list, "Measured": list, "Checked": list,
    "DisplayHdr": list, "DolbyVision": list, "Rates": list, "FrameRateMatch": str,
    "ServerConverts": list, "EightBitOnly": list, "HeightLimits": dict, "Delays": dict, "Reported": (dict, type(None)),
    "Firmware": str, "ToneMaps": dict, "Wiring": str, "TvHdr": str,
}
FIRMWARE = re.compile(r"^[A-Za-z0-9 ._:/-]{0,40}$")
# How the TV box was wired: straight into the TV, into the TV with sound back to the receiver over
# ARC or eARC, or through the receiver (the Companion's ReceiverSharing.Wirings).
WIRINGS = {"", "tv", "tv-receiver", "receiver-tv"}
# What HDR the TV takes from devices, from the box plugged straight into it (the Companion's
# ReceiverSharing.TvHdrOf): "none", HDR kinds joined by commas, or empty when not known.
TV_HDR = {"HDR10", "HLG", "DOVI", "HDR10Plus"}
MAX_DELAY_MS = 2000
MAX_LATENCY_MS = 500
TOKEN = re.compile(r"^[A-Za-z0-9:+_.-]{1,30}$")
RATE = re.compile(r"^\d{1,3}(\.\d{1,3})?$")
MAX_TOKENS = 20


def tokens(value, field, pattern=TOKEN):
    if not isinstance(value, list) or len(value) > MAX_TOKENS or any(not isinstance(v, str) or not pattern.match(v) for v in value):
        raise Refused(f"{field} holds only short names")
    return sorted(set(value))


def profiles(value, field):
    if not isinstance(value, list) or len(value) > MAX_TOKENS or any(isinstance(v, bool) or not isinstance(v, int) or not 0 <= v <= 20 for v in value):
        raise Refused(f"{field} holds only Dolby Vision profile numbers")
    return sorted(set(value))


def heights(value, field):
    if not isinstance(value, dict) or len(value) > MAX_TOKENS:
        raise Refused(f"{field} must be codecs and heights")
    out = {}
    for k, v in value.items():
        if not TOKEN.match(k) or isinstance(v, bool) or not isinstance(v, int) or not 1 <= v <= 4320:
            raise Refused(f"{field} must be codecs and heights")
        out[k] = v
    return dict(sorted(out.items()))


def tone_maps(value, field):
    """The playback test's HDR to SDR finding: "HDR10"/"HLG" → whether the decoder turned it into SDR."""
    if not isinstance(value, dict) or any(k not in ("HDR10", "HLG") or not isinstance(v, bool) for k, v in value.items()):
        raise Refused(f"{field} must say, for HDR10 and HLG, whether the decoder tone-mapped it")
    return dict(sorted(value.items()))


class Refused(Exception):
    pass


def reported(value, field):
    """What the HDMI device's EDID says: its name, lip-sync latencies, sound formats. Never a serial or address."""
    if value is None:
        return None
    if not isinstance(value, dict) or set(value) - {"Name", "VideoLatencyMs", "AudioLatencyMs", "Formats", "PcmChannels", "DtsX", "TruehdAtmos"}:
        raise Refused(f"{field} holds only Name, VideoLatencyMs, AudioLatencyMs, Formats, PcmChannels, DtsX and TruehdAtmos")
    name = text(value.get("Name", ""), field)
    if len(name) > MAX_MODEL:
        raise Refused(f"{field} Name is too long")
    out = {"Name": name}
    for k in ("VideoLatencyMs", "AudioLatencyMs"):
        v = value.get(k)
        if v is not None and (isinstance(v, bool) or not isinstance(v, int) or not 0 <= v <= MAX_LATENCY_MS):
            raise Refused(f"{field} {k} must be 0 to {MAX_LATENCY_MS} ms")
        out[k] = v
    channels = value.get("PcmChannels")
    if channels is not None and (isinstance(channels, bool) or not isinstance(channels, int) or not 1 <= channels <= 32):
        raise Refused(f"{field} PcmChannels must be 1 to 32")
    out["PcmChannels"] = channels
    out["Formats"] = formats(value.get("Formats", []), field)
    for k in ("DtsX", "TruehdAtmos"):
        if not isinstance(value.get(k, False), bool):
            raise Refused(f"{field} {k} must be true or false")
        out[k] = value.get(k, False)
    return out


def delays(value, field):
    """The phone's measured audio sync: Sound and Picture, each short names to whole milliseconds."""
    if not isinstance(value, dict) or set(value) - {"Sound", "Picture"}:
        raise Refused(f"{field} holds only Sound and Picture")
    out = {}
    for part in ("Sound", "Picture"):
        d = value.get(part, {})
        if not isinstance(d, dict) or len(d) > MAX_TOKENS:
            raise Refused(f"{field} {part} must be names and milliseconds")
        for k, v in d.items():
            if not TOKEN.match(k) or isinstance(v, bool) or not isinstance(v, int) or not -MAX_DELAY_MS <= v <= MAX_DELAY_MS:
                raise Refused(f"{field} {part} must be names and milliseconds")
        out[part] = dict(sorted(d.items()))
    return out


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
    tv = text(record.get("Tv", ""), "Tv")
    if len(tv) > MAX_MODEL:
        raise Refused("Tv is too long")
    if not receiver and not tv and not text(record.get("Device", ""), "Device"):
        raise Refused("A receiver, TV box or TV is needed")
    channels = record.get("MaxChannels")
    if channels is not None and (not isinstance(channels, int) or isinstance(channels, bool) or not 1 <= channels <= 32):
        raise Refused("MaxChannels must be 1 to 32")
    if not isinstance(record.get("DtsCoreOnly", False), bool):
        raise Refused("DtsCoreOnly must be true or false")
    model = text(record.get("Model", ""), "Model")
    if len(model) > MAX_MODEL:
        raise Refused("Model is too long")
    firmware = record.get("Firmware", "")
    if not isinstance(firmware, str) or not FIRMWARE.match(firmware.strip()):
        raise Refused("Firmware holds only a short version")
    wiring = record.get("Wiring", "")
    if not isinstance(wiring, str) or wiring.strip() not in WIRINGS:
        raise Refused("Wiring is tv, tv-receiver or receiver-tv")
    tv_hdr = record.get("TvHdr", "")
    if not isinstance(tv_hdr, str) or not (tv_hdr.strip() in ("", "none") or set(tv_hdr.strip().split(",")) <= TV_HDR):
        raise Refused("TvHdr is none or HDR kinds (HDR10, HLG, DOVI, HDR10Plus)")
    return {
        "Receiver": receiver,
        "Model": model,
        "Tv": tv,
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
        "DisplayHdr": tokens(record.get("DisplayHdr", []), "DisplayHdr"),
        "DolbyVision": profiles(record.get("DolbyVision", []), "DolbyVision"),
        "Rates": tokens(record.get("Rates", []), "Rates", RATE),
        "FrameRateMatch": text(record.get("FrameRateMatch", ""), "FrameRateMatch"),
        "ServerConverts": tokens(record.get("ServerConverts", []), "ServerConverts"),
        "EightBitOnly": tokens(record.get("EightBitOnly", []), "EightBitOnly"),
        "HeightLimits": heights(record.get("HeightLimits", {}), "HeightLimits"),
        "Delays": delays(record.get("Delays", {}), "Delays"),
        "Reported": reported(record.get("Reported"), "Reported"),
        "Firmware": firmware.strip(),
        "ToneMaps": tone_maps(record.get("ToneMaps", {}), "ToneMaps"),
        "Wiring": wiring.strip(),
        "TvHdr": ",".join(sorted(tv_hdr.strip().split(","))) if tv_hdr.strip() not in ("", "none") else tv_hdr.strip(),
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


def model_key(model):
    """One model however it's typed: "avr s540bt" and "AVR-S540BT" are both AVRS540BT."""
    return re.sub(r"[^A-Z0-9]+", "", model.upper())


def slug(name):
    return re.sub(r"[^a-z0-9]+", "-", name.lower()).strip("-") or "unnamed"


def folder_of(record):
    """Records are kept by receiver, or (with none) "tv-<model>", else "no-receiver"."""
    if record["Receiver"]:
        return slug(record["Receiver"])
    return "tv-" + slug(record["Tv"]) if record["Tv"] else "no-receiver"


def add(body_path, records_dir, issue):
    with open(body_path, encoding="utf-8") as f:
        record = from_issue(f.read())
    # The same record again (the same setup shared twice) adds nothing.
    same = json.dumps(record, sort_keys=True)
    for kept_issue, kept in records(records_dir):
        if json.dumps(kept, sort_keys=True) == same:
            raise Refused(f"Already in the database (#{kept_issue})")
    folder = os.path.join(records_dir, folder_of(record))
    os.makedirs(folder, exist_ok=True)
    path = os.path.join(folder, f"{int(issue)}.json")
    with open(path, "w", encoding="utf-8") as f:
        json.dump(record, f, indent=1, ensure_ascii=False, sort_keys=True)
        f.write("\n")
    return path, record


def records(records_dir):
    if not os.path.isdir(records_dir):
        return
    for root, _, files in os.walk(records_dir):
        for name in sorted(files):
            if name.endswith(".json"):
                with open(os.path.join(root, name), encoding="utf-8") as f:
                    # Checked again: a file edited by hand on the branch can't bring anything else in.
                    yield int(name[:-5]), check(json.load(f))


def tally(group, r):
    group["Records"] += 1
    for c in r["DecodedHere"]:
        group["DecodedHere"][c] = group["DecodedHere"].get(c, 0) + 1
    group["DtsCoreOnly"] += int(r["DtsCoreOnly"])


def group(**names):
    return dict(names, Records=0, DecodedHere={}, DtsCoreOnly=0)


def brand_of(hdmi, brands):
    upper = hdmi.upper()
    return next((b for b in brands if any(h.upper() in upper for h in b.get("Hdmi", []))), None)


def build(records_dir, out_dir, models_path=None):
    os.makedirs(out_dir, exist_ok=True)
    db_path = os.path.join(out_dir, "receivers.db")
    if os.path.exists(db_path):
        os.remove(db_path)
    db = sqlite3.connect(db_path)
    db.executescript("""
        CREATE TABLE records(issue INTEGER PRIMARY KEY, receiver TEXT NOT NULL, model TEXT, tv TEXT, connection TEXT, max_channels INTEGER,
            device TEXT, app TEXT, dts_core_only INTEGER NOT NULL, json TEXT NOT NULL, firmware TEXT);
        CREATE TABLE claims(issue INTEGER NOT NULL, format TEXT NOT NULL);
        CREATE TABLE decoded(issue INTEGER NOT NULL, codec TEXT NOT NULL);
        CREATE TABLE lines(issue INTEGER NOT NULL, kind TEXT NOT NULL, label TEXT NOT NULL, value TEXT NOT NULL);
        CREATE INDEX records_receiver ON records(receiver COLLATE NOCASE);
    """)
    summary = {}
    boxes = {}
    timings = {}
    shared_models = []
    shared_tvs = []
    tvs = {}
    count = 0
    for issue, r in records(records_dir):
        count += 1
        db.execute("INSERT INTO records VALUES (?,?,?,?,?,?,?,?,?,?,?)", (issue, r["Receiver"], r["Model"], r["Tv"], r["Connection"], r["MaxChannels"], r["Device"], r["App"], int(r["DtsCoreOnly"]), json.dumps(r, sort_keys=True), r.get("Firmware", "")))
        db.executemany("INSERT INTO claims VALUES (?,?)", [(issue, c) for c in r["Claims"]])
        db.executemany("INSERT INTO decoded VALUES (?,?)", [(issue, c) for c in r["DecodedHere"]])
        for kind in ("Plays", "Measured", "Checked"):
            db.executemany("INSERT INTO lines VALUES (?,?,?,?)", [(issue, kind, l["Label"], l["Value"]) for l in r[kind]])
        # The summary the apps can read: per receiver (HDMI name), how many sent records, what it
        # claims, what they decode; the same per model, per model and playing device, and per device.
        if r["Receiver"]:
            receiver_tally(summary, r)
        shared_models.append((r["Receiver"], r["Model"]))
        # A TV box plugged straight into a TV reports the TV's own HDMI name as "Receiver".
        shared_tvs.append((r["Receiver"], r["Tv"]))
        # Per playing device (the TV box), across receivers: what it has the server convert for its
        # picture; the same per TV it's plugged into.
        # Audio sync measured with this receiver and TV (the TV decides most of the picture's delay):
        # gathered per receiver + model + TV + box, and less narrowly, for a starting point elsewhere.
        rep = r["Reported"] or {}
        if r["Receiver"] and r["Tv"] and (r["Delays"].get("Sound") or r["Delays"].get("Picture") or (rep.get("VideoLatencyMs") is not None and rep.get("AudioLatencyMs") is not None)):
            timing_tally(timings, r)
        # What each TV takes from devices (tested straight in): per TV model, each answer counted.
        if r["Tv"] and r.get("TvHdr"):
            t = tvs.setdefault(model_key(r["Tv"]), {"Key": model_key(r["Tv"]), "Tv": r["Tv"], "Records": 0, "Results": {}})
            t["Records"] += 1
            t["Results"][r["TvHdr"]] = t["Results"].get(r["TvHdr"], 0) + 1
        if r["Device"]:
            b = boxes.setdefault(r["Device"].upper(), dict(picture_group(Device=r["Device"]), Tvs={}))
            picture_tally(b, r)
            if r["Tv"]:
                picture_tally(b["Tvs"].setdefault(model_key(r["Tv"]), picture_group(Tv=r["Tv"])), r)
    db.commit()
    db.close()
    write_outputs(out_dir, models_path, summary, boxes, shared_models, shared_tvs, timings, tvs)
    return count


def delay_key(receiver, model, tv, device, firmware="", wiring=""):
    """One setup's key in summary.json's Delays: the Companion builds the same to look it up (with the receiver's firmware or the wiring, a narrower key)."""
    key = "|".join((receiver.strip().upper(), model_key(model), model_key(tv), device.strip().upper()))
    if firmware.strip():
        key += "|" + firmware.strip().upper()
    if wiring.strip():
        key += "|W:" + wiring.strip()
    return key


def timing_tally(timings, r):
    models = {model_key(r["Model"]): r["Model"], "": ""}
    devices = {r["Device"].strip().upper(): r["Device"], "": ""}
    # Each setup also on its own receiver firmware, where the record says it: a firmware update can change lip-sync.
    firmwares = {"", r.get("Firmware", "").strip()}
    # And on its own wiring: the delays add up differently through the TV and through the receiver.
    wirings = {"", r.get("Wiring", "").strip()}
    for model, device, firmware, wiring in itertools.product(models.values(), devices.values(), firmwares, wirings):
        key = delay_key(r["Receiver"], model, r["Tv"], device, firmware, wiring)
        t = timings.setdefault(key, {"Key": key, "Receiver": r["Receiver"], "Model": model, "Tv": r["Tv"], "Device": device, "Firmware": firmware, "Wiring": wiring, "Records": 0, "Sound": {}, "Picture": {},
                                     "ReportedRecords": 0, "ReportedVideoMs": [], "ReportedAudioMs": []})
        if r["Delays"].get("Sound") or r["Delays"].get("Picture"):
            t["Records"] += 1
            for part in ("Sound", "Picture"):
                for k, v in r["Delays"].get(part, {}).items():
                    t[part].setdefault(k, []).append(v)
        rep = r["Reported"] or {}
        if rep.get("VideoLatencyMs") is not None and rep.get("AudioLatencyMs") is not None:
            t["ReportedRecords"] += 1
            t["ReportedVideoMs"].append(rep["VideoLatencyMs"])
            t["ReportedAudioMs"].append(rep["AudioLatencyMs"])


def median(values):
    v = sorted(values)
    n = len(v)
    return v[n // 2] if n % 2 else round((v[n // 2 - 1] + v[n // 2]) / 2)


def picture_group(**names):
    return dict(names, Records=0, ServerConverts={}, EightBitOnly={}, HeightLimited={}, ToneMapTried={}, ToneMapped={})


def picture_tally(b, r):
    b["Records"] += 1
    for c in r["ServerConverts"]:
        b["ServerConverts"][c] = b["ServerConverts"].get(c, 0) + 1
    for c in r["EightBitOnly"]:
        b["EightBitOnly"][c] = b["EightBitOnly"].get(c, 0) + 1
    for c, h in r["HeightLimits"].items():
        if h <= 1080:
            b["HeightLimited"][c] = b["HeightLimited"].get(c, 0) + 1
    # HDR to SDR on the box's own decoder: how many tried each kind, and how many saw it work.
    for kind, done in r.get("ToneMaps", {}).items():
        b["ToneMapTried"][kind] = b["ToneMapTried"].get(kind, 0) + 1
        if done:
            b["ToneMapped"][kind] = b["ToneMapped"].get(kind, 0) + 1


def receiver_tally(summary, r):
    s = summary.setdefault(r["Receiver"].upper(), dict(group(Receiver=r["Receiver"]), Claims={}, Models={}, Devices={}))
    tally(s, r)
    for c in r["Claims"]:
        s["Claims"][c] = s["Claims"].get(c, 0) + 1
    if r["Device"]:
        tally(s["Devices"].setdefault(r["Device"].upper(), group(Device=r["Device"])), r)
    if r["Model"]:
        m = s["Models"].setdefault(model_key(r["Model"]), dict(group(Model=r["Model"]), Devices={}))
        tally(m, r)
        if r["Device"]:
            tally(m["Devices"].setdefault(r["Device"].upper(), group(Device=r["Device"])), r)


def write_outputs(out_dir, models_path, summary, boxes, shared_models, shared_tvs, timings=None, tvs=None):
    def listed(d):
        return sorted(d.values(), key=lambda g: (-g["Records"], next(v for k, v in g.items() if k in ("Model", "Device", "Tv"))))
    for b in boxes.values():
        b["Tvs"] = listed(b["Tvs"])
    for s in summary.values():
        for m in s["Models"].values():
            m["Devices"] = listed(m["Devices"])
        s["Models"] = listed(s["Models"])
        s["Devices"] = listed(s["Devices"])
    with open(os.path.join(out_dir, "summary.json"), "w", encoding="utf-8") as f:
        json.dump({
            "Receivers": sorted(summary.values(), key=lambda s: s["Receiver"].upper()),
            "Boxes": sorted(boxes.values(), key=lambda b: b["Device"].upper()),
            # Each way out's and picture's median, per setup.
            "Delays": sorted(({**t, "Sound": {k: median(v) for k, v in t["Sound"].items()}, "Picture": {k: median(v) for k, v in t["Picture"].items()},
                               "ReportedVideoMs": median(t["ReportedVideoMs"]) if t["ReportedVideoMs"] else None,
                               "ReportedAudioMs": median(t["ReportedAudioMs"]) if t["ReportedAudioMs"] else None}
                              for t in (timings or {}).values()), key=lambda t: t["Key"]),
            # What each TV takes from devices: the answer most setups gave ("none" or HDR kinds), and every count.
            "Tvs": sorted(({**t, "Hdr": max(t["Results"].items(), key=lambda kv: (kv[1], kv[0]))[0]} for t in (tvs or {}).values()), key=lambda t: t["Key"]),
        }, f, indent=1, ensure_ascii=False, sort_keys=True)
        f.write("\n")
    # The models the apps offer: the starting list, and every model shared (under its brand by the HDMI name).
    with open(models_path or os.path.join(os.path.dirname(os.path.abspath(__file__)), "receiver-models.json"), encoding="utf-8") as f:
        starting = json.load(f)

    def merged(brands, shared):
        """The starting brands with every shared model added under the brand its HDMI name (or its own name) names."""
        other = []
        for hdmi, model in shared:
            if not model:
                continue
            brand = brand_of(hdmi, brands) or next((b for b in brands if b["Brand"].upper() in model.upper()), None)
            names = brand["Models"] if brand else other
            if all(model_key(m) != model_key(model) for m in names):
                names.append(model)
        out = [{"Brand": b["Brand"], "Hdmi": b.get("Hdmi", []), "Models": sorted(b["Models"], key=str.upper)} for b in brands]
        if other:
            out.append({"Brand": "Other", "Hdmi": [], "Models": sorted(other, key=str.upper)})
        return out

    with open(os.path.join(out_dir, "models.json"), "w", encoding="utf-8") as f:
        json.dump({"Brands": merged(starting["Brands"], shared_models), "Tvs": merged(starting.get("Tvs", []), shared_tvs)}, f, indent=1, ensure_ascii=False)
        f.write("\n")


if __name__ == "__main__":
    command, *args = sys.argv[1:] or [""]
    try:
        if command == "add" and len(args) == 3:
            path, record = add(*args)
            print(f"Added {record['Receiver'] or record['Tv'] or 'no receiver'} ({record['Device'] or 'a device'}) as {path}")
        elif command == "build" and len(args) in (2, 3):
            print(f"Built from {build(*args)} records")
        else:
            sys.exit(__doc__)
    except Refused as e:
        # The workflow shows this to whoever opened the issue.
        print(f"Not added: {e}", file=sys.stderr)
        sys.exit(2)
