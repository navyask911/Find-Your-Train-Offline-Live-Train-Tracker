#!/usr/bin/env python3
"""Build a separate, fallback-safe All-India bus SQLite asset from licensed CSV/JSON seeds."""
from __future__ import annotations
import argparse, csv, hashlib, json, math, os, re, shutil, sqlite3, subprocess, sys, tempfile, unicodedata
from datetime import datetime, timezone
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
DEFAULT_INPUT = ROOT / "scripts/data/bus_seed"
DEFAULT_DB = ROOT / "android/app/src/main/assets/bus_india.db"
DEFAULT_MANIFEST = ROOT / "android/app/src/main/assets/bus_manifest.json"
DAYS = {v:i for i,v in enumerate(("MON","TUE","WED","THU","FRI","SAT","SUN"))}
OPERATOR_TYPES = {"SRTC","PRIVATE","CITY_TRANSIT","PUBLIC_OTHER"}
BUS_TYPES = {"AC_SLEEPER","AC_SEATER","NON_AC","VOLVO","EXPRESS","ORDINARY","ELECTRIC","CITY","MINI","UNKNOWN"}

SCHEMA = """
PRAGMA foreign_keys=ON;
CREATE TABLE IF NOT EXISTS bus_meta(meta_key TEXT PRIMARY KEY,meta_value TEXT NOT NULL);
CREATE TABLE IF NOT EXISTS bus_sources(
 source_id INTEGER PRIMARY KEY,source_code TEXT NOT NULL UNIQUE,source_name TEXT NOT NULL,source_url TEXT NOT NULL,
 source_format TEXT NOT NULL CHECK(source_format IN('GTFS','CSV','JSON','MANUAL')),license_name TEXT,attribution_text TEXT,
 redistribution_allowed INTEGER NOT NULL DEFAULT 0 CHECK(redistribution_allowed IN(0,1)),enabled INTEGER NOT NULL DEFAULT 1 CHECK(enabled IN(0,1)),
 last_checked_at_utc TEXT,last_success_at_utc TEXT,last_sha256 TEXT,
 source_status TEXT NOT NULL DEFAULT 'PENDING' CHECK(source_status IN('PENDING','OK','STALE','ERROR')),last_error TEXT);
CREATE TABLE IF NOT EXISTS bus_operators(
 operator_id INTEGER PRIMARY KEY,operator_code TEXT NOT NULL UNIQUE,operator_name TEXT NOT NULL,
 operator_type TEXT NOT NULL CHECK(operator_type IN('SRTC','PRIVATE','CITY_TRANSIT','PUBLIC_OTHER')),
 state TEXT NOT NULL,source_url TEXT NOT NULL,source_id INTEGER REFERENCES bus_sources(source_id));
CREATE TABLE IF NOT EXISTS bus_stops(
 stop_id INTEGER PRIMARY KEY,stop_key TEXT NOT NULL UNIQUE,stop_name TEXT NOT NULL,city TEXT NOT NULL,state TEXT NOT NULL,
 lat REAL,lng REAL,is_major_hub INTEGER NOT NULL DEFAULT 0 CHECK(is_major_hub IN(0,1)),source_id INTEGER REFERENCES bus_sources(source_id),source_stop_key TEXT,
 CHECK((lat IS NULL AND lng IS NULL) OR (lat BETWEEN -90 AND 90 AND lng BETWEEN -180 AND 180)),UNIQUE(source_id,source_stop_key));
CREATE TABLE IF NOT EXISTS bus_routes(
 route_id INTEGER PRIMARY KEY,operator_id INTEGER NOT NULL REFERENCES bus_operators(operator_id),source_id INTEGER NOT NULL REFERENCES bus_sources(source_id),
 source_route_key TEXT NOT NULL,route_name TEXT NOT NULL,origin_stop_id INTEGER REFERENCES bus_stops(stop_id),destination_stop_id INTEGER REFERENCES bus_stops(stop_id),
 distance_km REAL,bus_type TEXT NOT NULL DEFAULT 'UNKNOWN' CHECK(bus_type IN('AC_SLEEPER','AC_SEATER','NON_AC','VOLVO','EXPRESS','ORDINARY','ELECTRIC','CITY','MINI','UNKNOWN')),
 days_of_run_mask INTEGER CHECK(days_of_run_mask IS NULL OR days_of_run_mask BETWEEN 1 AND 127),source_url TEXT NOT NULL,updated_at_utc TEXT NOT NULL,
 is_active INTEGER NOT NULL DEFAULT 1 CHECK(is_active IN(0,1)),CHECK(distance_km IS NULL OR distance_km>0),UNIQUE(source_id,source_route_key));
CREATE TABLE IF NOT EXISTS bus_trips(
 trip_id TEXT PRIMARY KEY,route_id INTEGER NOT NULL,source_id INTEGER NOT NULL REFERENCES bus_sources(source_id),source_trip_key TEXT NOT NULL,
 service_days_mask INTEGER CHECK(service_days_mask IS NULL OR service_days_mask BETWEEN 1 AND 127),updated_at_utc TEXT NOT NULL,
 UNIQUE(source_id,source_trip_key),UNIQUE(trip_id,route_id),FOREIGN KEY(route_id) REFERENCES bus_routes(route_id));
CREATE TABLE IF NOT EXISTS bus_schedules(
 schedule_id INTEGER PRIMARY KEY,trip_id TEXT NOT NULL,route_id INTEGER NOT NULL,stop_id INTEGER NOT NULL REFERENCES bus_stops(stop_id),
 stop_sequence INTEGER NOT NULL CHECK(stop_sequence>0),arrival_time TEXT,departure_time TEXT,day_offset INTEGER NOT NULL DEFAULT 0 CHECK(day_offset BETWEEN 0 AND 3),
 CHECK(arrival_time IS NULL OR (length(arrival_time)=5 AND arrival_time GLOB '[0-2][0-9]:[0-5][0-9]' AND CAST(substr(arrival_time,1,2) AS INTEGER)<24)),
 CHECK(departure_time IS NULL OR (length(departure_time)=5 AND departure_time GLOB '[0-2][0-9]:[0-5][0-9]' AND CAST(substr(departure_time,1,2) AS INTEGER)<24)),
 UNIQUE(trip_id,stop_sequence),FOREIGN KEY(trip_id,route_id) REFERENCES bus_trips(trip_id,route_id));
CREATE INDEX IF NOT EXISTS idx_bus_routes_op ON bus_routes(operator_id,is_active);
CREATE INDEX IF NOT EXISTS idx_bus_routes_od ON bus_routes(origin_stop_id,destination_stop_id);
CREATE INDEX IF NOT EXISTS idx_bus_stops_city ON bus_stops(state,city,stop_name);
CREATE INDEX IF NOT EXISTS idx_bus_trips_route ON bus_trips(route_id);
CREATE INDEX IF NOT EXISTS idx_bus_schedules_trip_seq ON bus_schedules(trip_id,stop_sequence);
CREATE INDEX IF NOT EXISTS idx_bus_schedules_stop ON bus_schedules(stop_id);
CREATE VIRTUAL TABLE IF NOT EXISTS bus_stops_fts USING fts5(stop_name,city,content='bus_stops',content_rowid='stop_id',tokenize='unicode61 remove_diacritics 2');
CREATE TRIGGER IF NOT EXISTS bus_stops_ai AFTER INSERT ON bus_stops BEGIN INSERT INTO bus_stops_fts(rowid,stop_name,city) VALUES(new.stop_id,new.stop_name,new.city); END;
CREATE TRIGGER IF NOT EXISTS bus_stops_ad AFTER DELETE ON bus_stops BEGIN INSERT INTO bus_stops_fts(bus_stops_fts,rowid,stop_name,city) VALUES('delete',old.stop_id,old.stop_name,old.city); END;
CREATE TRIGGER IF NOT EXISTS bus_stops_au AFTER UPDATE ON bus_stops BEGIN
 INSERT INTO bus_stops_fts(bus_stops_fts,rowid,stop_name,city) VALUES('delete',old.stop_id,old.stop_name,old.city);
 INSERT INTO bus_stops_fts(rowid,stop_name,city) VALUES(new.stop_id,new.stop_name,new.city); END;
PRAGMA user_version=1;
"""

def utcnow():
    return datetime.now(timezone.utc).replace(microsecond=0).isoformat().replace("+00:00","Z")

def clean(value, required=False):
    value = " ".join(unicodedata.normalize("NFKC",str(value or "")).split())
    if required and not value: raise ValueError("Required source field is missing")
    return value or None

def field(row,*names,required=False):
    row = {str(k).strip().lower():v for k,v in row.items()}
    for name in names:
        if row.get(name.lower()) not in (None,""): return row[name.lower()]
    if required: raise ValueError("Missing required field; expected one of "+", ".join(names))
    return None

def slug(value):
    value = unicodedata.normalize("NFKD",value).encode("ascii","ignore").decode().lower()
    return re.sub(r"[^a-z0-9]+","-",value).strip("-")

def boolean(value):
    if value in (None,"",0,False,"0","false","no"): return 0
    if value in (1,True,"1","true","yes","hub","major"): return 1
    raise ValueError(f"Invalid boolean {value!r}")

def number(value,label):
    if value in (None,""): return None
    result = float(value)
    if not math.isfinite(result): raise ValueError(f"Invalid {label}")
    return result

def day_mask(value):
    if value in (None,""): return None
    if isinstance(value,int) or str(value).isdigit():
        result = int(value)
        if 1 <= result <= 127: return result
    result = 0
    for day in re.split(r"[,;| ]+",str(value).upper()):
        day = day[:3]
        if day not in DAYS: raise ValueError(f"Invalid service day {day!r}")
        result |= 1 << DAYS[day]
    if not result: raise ValueError("Empty service-day mask")
    return result

def normal_time(value,offset=0):
    offset = int(offset or 0)
    if value in (None,""):
        if not 0 <= offset <= 3: raise ValueError("day_offset outside 0..3")
        return None,offset
    m = re.fullmatch(r"(\d{1,3}):(\d{2})(?::(\d{2}))?",str(value).strip())
    if not m: raise ValueError(f"Invalid time {value!r}")
    hour,minute,second = int(m[1]),int(m[2]),int(m[3] or 0)
    if minute>59 or second>59 or hour>71: raise ValueError(f"Invalid time {value!r}")
    day,mins = divmod(hour*60+minute,1440); offset += day
    if not 0 <= offset <= 3: raise ValueError(f"day_offset outside 0..3 for {value!r}")
    return f"{mins//60:02d}:{mins%60:02d}",offset

def read_rows(path):
    if path.suffix.lower() in (".csv",".txt"):
        with path.open(encoding="utf-8-sig",newline="") as f: return list(csv.DictReader(f))
    data = json.loads(path.read_text(encoding="utf-8"))
    if isinstance(data,dict): data = next((data[k] for k in ("data","records","items","rows") if isinstance(data.get(k),list)),None)
    if not isinstance(data,list) or any(not isinstance(x,dict) for x in data): raise ValueError(f"Expected an array of objects in {path}")
    return data

def load_source(folder):
    cfg = json.loads((folder/"source.json").read_text(encoding="utf-8"))
    required = ("source_code","source_name","source_url","source_format","license_name","attribution_text")
    if not isinstance(cfg,dict) or any(not clean(cfg.get(k)) for k in required): raise ValueError("source.json missing provenance fields")
    if cfg["source_format"] not in ("GTFS","CSV","JSON","MANUAL"): raise ValueError("Unsupported source_format")
    if cfg.get("redistribution_allowed") is not True: raise ValueError("Source is not marked redistribution_allowed=true")
    files = cfg.get("files",{})
    if not isinstance(files,dict): raise ValueError("source.json files must be an object")
    data, digest = {}, hashlib.sha256((folder/"source.json").read_bytes())
    for name in ("operators","stops","routes","trips","schedules"):
        options = [files[name]] if files.get(name) else [name+ext for ext in (".csv",".json",".txt")]
        path = next((folder/p for p in options if p and (folder/p).is_file()),None)
        data[name] = read_rows(path) if path else []
        if path: digest.update(name.encode()+path.name.encode()+path.read_bytes())
    if not any(data.values()): raise ValueError("No supported seed tables found")
    return cfg,data,digest.hexdigest()

def source_id(conn,cfg,checked):
    allowed = int(cfg.get("redistribution_allowed") is True)
    conn.execute("""INSERT INTO bus_sources(source_code,source_name,source_url,source_format,license_name,attribution_text,redistribution_allowed,enabled,last_checked_at_utc,source_status)
    VALUES(?,?,?,?,?,?,?,?,?,'PENDING') ON CONFLICT(source_code) DO UPDATE SET source_name=excluded.source_name,source_url=excluded.source_url,source_format=excluded.source_format,license_name=excluded.license_name,attribution_text=excluded.attribution_text,redistribution_allowed=excluded.redistribution_allowed,enabled=excluded.enabled,last_checked_at_utc=excluded.last_checked_at_utc,source_status='PENDING',last_error=NULL""",
    (cfg["source_code"],cfg["source_name"],cfg["source_url"],cfg["source_format"],cfg["license_name"],cfg["attribution_text"],allowed,int(cfg.get("enabled",True)),checked))
    return conn.execute("SELECT source_id FROM bus_sources WHERE source_code=?",(cfg["source_code"],)).fetchone()[0]

def import_source(conn,sid,cfg,data,checked):
    url = cfg["source_url"]; counts = {k:0 for k in ("operators","stops","routes","trips","schedules")}
    ops,stops,routes,trips = {},{},{},{}
    for r in data["operators"]:
        code = clean(field(r,"operator_code","operator_id","agency_id","operator","agency",required=True),True)
        name = clean(field(r,"operator_name","name","agency_name",required=True),True)
        state = clean(field(r,"state","state_name",required=True),True)
        kind = clean(field(r,"operator_type","type",required=True),True).upper().replace(" ","_")
        if kind not in OPERATOR_TYPES: raise ValueError(f"Invalid operator_type {kind}")
        u = clean(field(r,"source_url","operator_url","url")) or url
        conn.execute("""INSERT INTO bus_operators(operator_code,operator_name,operator_type,state,source_url,source_id) VALUES(?,?,?,?,?,?)
        ON CONFLICT(operator_code) DO UPDATE SET operator_name=excluded.operator_name,operator_type=excluded.operator_type,state=excluded.state,source_url=excluded.source_url,source_id=excluded.source_id""",(code,name,kind,state,u,sid))
        ops[code] = conn.execute("SELECT operator_id FROM bus_operators WHERE operator_code=?",(code,)).fetchone()[0]; counts["operators"] += 1
    for r in data["stops"]:
        name = clean(field(r,"stop_name","name","stop","station_name",required=True),True)
        city = clean(field(r,"city","town","municipality",required=True),True)
        state = clean(field(r,"state","state_name",required=True),True)
        lat = number(field(r,"lat","latitude"),"latitude"); lng = number(field(r,"lng","lon","longitude"),"longitude")
        if (lat is None)!=(lng is None): raise ValueError("Both latitude and longitude must be supplied together")
        if lat is not None and not (-90<=lat<=90 and -180<=lng<=180): raise ValueError("Coordinates out of range")
        hub = boolean(field(r,"is_major_hub","hub","major"))
        skey = clean(field(r,"source_stop_key","stop_key","stop_id","station_id","id"))
        key = "|".join(slug(x) for x in (state,city,name))
        existing = conn.execute("SELECT stop_id FROM bus_stops WHERE stop_key=?",(key,)).fetchone()
        if existing: stop_id = existing[0]
        else:
            conn.execute("INSERT INTO bus_stops(stop_key,stop_name,city,state,lat,lng,is_major_hub,source_id,source_stop_key) VALUES(?,?,?,?,?,?,?,?,?)",(key,name,city,state,lat,lng,hub,sid,skey))
            stop_id = conn.execute("SELECT stop_id FROM bus_stops WHERE stop_key=?",(key,)).fetchone()[0]
        if skey: stops[skey] = stop_id
        counts["stops"] += 1
    def stop_ref(key):
        key = clean(key,True)
        if key in stops: return stops[key]
        row = conn.execute("SELECT stop_id FROM bus_stops WHERE source_id=? AND source_stop_key=?",(sid,key)).fetchone()
        if row: return row[0]
        raise ValueError(f"Unknown source stop key {key!r}")
    for r in data["routes"]:
        key = clean(field(r,"source_route_key","route_key","route_id","id",required=True),True)
        op_code = clean(field(r,"operator_code","agency_id","operator_code_id"))
        op_name = clean(field(r,"operator_name","operator","agency_name"))
        op_id = ops.get(op_code) if op_code else None
        if op_id is None and op_name:
            row = conn.execute("SELECT operator_id FROM bus_operators WHERE operator_name=?",(op_name,)).fetchone()
            op_id = row[0] if row else None
        if op_id is None:
            row = conn.execute("SELECT operator_id FROM bus_operators WHERE source_id=? ORDER BY operator_id LIMIT 1",(sid,)).fetchone()
            op_id = row[0] if row else None
        if op_id is None: raise ValueError(f"Route {key} has no resolvable operator")
        name = clean(field(r,"route_name","name","long_name"),True)
        kind = (clean(field(r,"bus_type","vehicle_type","service_type")) or "UNKNOWN").upper().replace(" ","_").replace("-","_")
        if kind not in BUS_TYPES: kind = "UNKNOWN"
        distance = number(field(r,"distance_km","distance"),"distance_km")
        days = day_mask(field(r,"days_of_run_mask","days_of_run","service_days"))
        origin_key = field(r,"origin_stop_id","origin_stop_key","origin")
        dest_key = field(r,"destination_stop_id","destination_stop_key","destination")
        origin = stop_ref(origin_key) if origin_key not in (None,"") else None
        dest = stop_ref(dest_key) if dest_key not in (None,"") else None
        conn.execute("""INSERT INTO bus_routes(operator_id,source_id,source_route_key,route_name,origin_stop_id,destination_stop_id,distance_km,bus_type,days_of_run_mask,source_url,updated_at_utc)
        VALUES(?,?,?,?,?,?,?,?,?,?,?) ON CONFLICT(source_id,source_route_key) DO UPDATE SET operator_id=excluded.operator_id,route_name=excluded.route_name,origin_stop_id=COALESCE(excluded.origin_stop_id,bus_routes.origin_stop_id),destination_stop_id=COALESCE(excluded.destination_stop_id,bus_routes.destination_stop_id),distance_km=COALESCE(excluded.distance_km,bus_routes.distance_km),bus_type=excluded.bus_type,days_of_run_mask=COALESCE(excluded.days_of_run_mask,bus_routes.days_of_run_mask),source_url=excluded.source_url,updated_at_utc=excluded.updated_at_utc,is_active=1""",(op_id,sid,key,name,origin,dest,distance,kind,days,url,checked))
        routes[key] = conn.execute("SELECT route_id FROM bus_routes WHERE source_id=? AND source_route_key=?",(sid,key)).fetchone()[0]; counts["routes"] += 1
    for r in data["trips"]:
        key = clean(field(r,"source_trip_key","trip_key","trip_id","id",required=True),True)
        route_key = clean(field(r,"source_route_key","route_key","route_id",required=True),True)
        if route_key not in routes: raise ValueError(f"Unknown route key {route_key!r}")
        days = day_mask(field(r,"service_days_mask","days_of_run","service_days"))
        trip_id = f"{sid}:{slug(key)}"
        conn.execute("""INSERT INTO bus_trips(trip_id,route_id,source_id,source_trip_key,service_days_mask,updated_at_utc) VALUES(?,?,?,?,?,?)
        ON CONFLICT(source_id,source_trip_key) DO UPDATE SET route_id=excluded.route_id,service_days_mask=COALESCE(excluded.service_days_mask,bus_trips.service_days_mask),updated_at_utc=excluded.updated_at_utc""",(trip_id,routes[route_key],sid,key,days,checked))
        row = conn.execute("SELECT trip_id FROM bus_trips WHERE source_id=? AND source_trip_key=?",(sid,key)).fetchone()
        trips[key] = row[0]; counts["trips"] += 1
    incoming = {}
    for r in data["schedules"]:
        key = clean(field(r,"source_trip_key","trip_key","trip_id",required=True),True)
        seq = int(field(r,"stop_sequence","stop_seq","sequence","stop_order",required=True))
        incoming.setdefault(key,[]).append(seq)
    for key, seqs in incoming.items():
        seq = sorted(seqs)
        if key not in trips: raise ValueError(f"Unknown trip key {key!r}")
        if len(seq)<2 or seq != list(range(1,len(seq)+1)): raise ValueError(f"Trip {key!r} has missing/non-contiguous incoming stop_sequence: {seq}")
    for r in data["schedules"]:
        key = clean(field(r,"source_trip_key","trip_key","trip_id",required=True),True)
        trip = conn.execute("SELECT trip_id,route_id FROM bus_trips WHERE source_id=? AND source_trip_key=?",(sid,key)).fetchone()
        if not trip: raise ValueError(f"Unknown trip key {key!r}")
        stop = stop_ref(field(r,"source_stop_key","stop_key","stop_id","station_id",required=True))
        seq = int(field(r,"stop_sequence","stop_seq","sequence","stop_order",required=True))
        offset = int(field(r,"day_offset","arrival_day_offset","departure_day_offset") or 0)
        arr,arr_day = normal_time(field(r,"arrival_time","arrival","arr_time"),offset)
        dep,dep_day = normal_time(field(r,"departure_time","departure","dep_time"),offset)
        conn.execute("""INSERT INTO bus_schedules(trip_id,route_id,stop_id,stop_sequence,arrival_time,departure_time,day_offset) VALUES(?,?,?,?,?,?,?)
        ON CONFLICT(trip_id,stop_sequence) DO UPDATE SET stop_id=excluded.stop_id,arrival_time=excluded.arrival_time,departure_time=excluded.departure_time,day_offset=excluded.day_offset""",(trip[0],trip[1],stop,seq,arr,dep,max(arr_day,dep_day)))
        counts["schedules"] += 1
    for key,route_id in routes.items():
        trip = conn.execute("SELECT trip_id FROM bus_trips WHERE source_id=? AND route_id=? ORDER BY source_trip_key LIMIT 1",(sid,route_id)).fetchone()
        if trip:
            ends = conn.execute("SELECT stop_id FROM bus_schedules WHERE trip_id=? ORDER BY stop_sequence",(trip[0],)).fetchall()
            if len(ends)>=2:
                conn.execute("UPDATE bus_routes SET origin_stop_id=COALESCE(origin_stop_id,?),destination_stop_id=COALESCE(destination_stop_id,?) WHERE route_id=?",(ends[0][0],ends[-1][0],route_id))
    return counts

def validate(conn):
    if conn.execute("PRAGMA quick_check").fetchone()[0] != "ok": raise RuntimeError("PRAGMA quick_check failed")
    if conn.execute("PRAGMA foreign_key_check").fetchall(): raise RuntimeError("PRAGMA foreign_key_check failed")
    for table,key in (("bus_operators","operator_code"),("bus_stops","stop_key")):
        if conn.execute(f"SELECT 1 FROM {table} GROUP BY {key} HAVING COUNT(*)>1 LIMIT 1").fetchone(): raise RuntimeError(f"Duplicate {table}.{key}")
    for table,key in (("bus_routes","source_route_key"),("bus_trips","source_trip_key")):
        if conn.execute(f"SELECT 1 FROM {table} GROUP BY source_id,{key} HAVING COUNT(*)>1 LIMIT 1").fetchone(): raise RuntimeError(f"Duplicate {table}.{key}")
    for (trip,) in conn.execute("SELECT trip_id FROM bus_trips"):
        seq = [r[0] for r in conn.execute("SELECT stop_sequence FROM bus_schedules WHERE trip_id=? ORDER BY stop_sequence",(trip,))]
        if len(seq)<2 or seq != list(range(1,len(seq)+1)): raise RuntimeError(f"Invalid stop_sequence for {trip}: {seq}")
    conn.execute("INSERT INTO bus_stops_fts(bus_stops_fts) VALUES('rebuild')")

def coverage(conn):
    return {name:int(conn.execute(f"SELECT COUNT(*) FROM {table}").fetchone()[0]) for name,table in (("operators","bus_operators"),("stops","bus_stops"),("routes","bus_routes"),("trips","bus_trips"),("stop_time_records","bus_schedules"))}

def write_manifest(db,conn,path,url):
    raw,checked = db.read_bytes(),utcnow()
    sources = [dict(r) for r in conn.execute("SELECT source_code,source_name,source_url,source_format,license_name,attribution_text,source_status,last_checked_at_utc,last_success_at_utc,last_sha256,last_error FROM bus_sources ORDER BY source_code")]
    result = {"manifest_version":1,"schema_version":1,"generated_at_utc":checked,"database":{"filename":db.name,"sha256":hashlib.sha256(raw).hexdigest(),"size_bytes":len(raw),"url":url},"coverage":coverage(conn),"sources":sources}
    path.parent.mkdir(parents=True,exist_ok=True); temp = path.with_suffix(path.suffix+".tmp")
    temp.write_text(json.dumps(result,ensure_ascii=False,indent=2,sort_keys=True)+"\n",encoding="utf-8"); os.replace(temp,path)
    return result

def download_kaggle_seed(dataset,destination):
    """Optional, disabled pending independent licence and column review."""
    if not os.environ.get("KAGGLE_API_TOKEN") or os.environ.get("BUS_KAGGLE_LICENSE_VERIFIED")!="1":
        raise RuntimeError("KAGGLE_API_TOKEN and BUS_KAGGLE_LICENSE_VERIFIED=1 are required")
    subprocess.run(["kaggle","datasets","download","-d",dataset,"-p",str(destination),"--unzip","--force"],check=True)

def build(input_dir=DEFAULT_INPUT,database=DEFAULT_DB,manifest_path=DEFAULT_MANIFEST,database_url=None):
    input_dir,database,manifest_path = Path(input_dir),Path(database),Path(manifest_path)
    database.parent.mkdir(parents=True,exist_ok=True); manifest_path.parent.mkdir(parents=True,exist_ok=True)
    folders = sorted(p for p in input_dir.iterdir() if p.is_dir() and not p.name.startswith((".","_"))) if input_dir.exists() else []
    with tempfile.TemporaryDirectory(prefix="bus-build-",dir=database.parent) as temp:
        staged = Path(temp)/database.name
        if database.is_file(): shutil.copy2(database,staged)
        conn = sqlite3.connect(staged); conn.row_factory = sqlite3.Row; conn.execute("PRAGMA foreign_keys=ON")
        if not database.is_file(): conn.execute("PRAGMA page_size=512")
        try:
            conn.executescript(SCHEMA)
            conn.execute("INSERT INTO bus_meta VALUES('schema_version','1') ON CONFLICT(meta_key) DO UPDATE SET meta_value='1'")
            conn.execute("INSERT INTO bus_meta VALUES('database_kind','BUS_INDIA') ON CONFLICT(meta_key) DO UPDATE SET meta_value='BUS_INDIA'")
            for folder in folders:
                checked,cfg = utcnow(),None
                try:
                    cfg,data,digest = load_source(folder); sid = source_id(conn,cfg,checked)
                    conn.execute("SAVEPOINT source_import")
                    counts = import_source(conn,sid,cfg,data,checked)
                    conn.execute("RELEASE SAVEPOINT source_import")
                    conn.execute("UPDATE bus_sources SET source_status='OK',last_checked_at_utc=?,last_success_at_utc=?,last_sha256=?,last_error=NULL WHERE source_id=?",(checked,checked,digest,sid))
                    conn.execute("INSERT INTO bus_meta VALUES(?,?) ON CONFLICT(meta_key) DO UPDATE SET meta_value=excluded.meta_value",(f"last_import:{cfg['source_code']}",json.dumps(counts,sort_keys=True)))
                except Exception as exc:
                    if conn.in_transaction:
                        try: conn.execute("ROLLBACK TO SAVEPOINT source_import"); conn.execute("RELEASE SAVEPOINT source_import")
                        except sqlite3.Error: pass
                    if cfg is None and (folder/"source.json").is_file():
                        try:
                            candidate = json.loads((folder/"source.json").read_text(encoding="utf-8"))
                            keys = ("source_code","source_name","source_url","source_format","license_name","attribution_text")
                            if isinstance(candidate,dict) and all(clean(candidate.get(k)) for k in keys): cfg = candidate
                        except (OSError,json.JSONDecodeError): pass
                    if cfg and cfg.get("source_code"):
                        try:
                            row = conn.execute("SELECT source_id,last_success_at_utc FROM bus_sources WHERE source_code=?",(cfg["source_code"],)).fetchone()
                            if row:
                                conn.execute("UPDATE bus_sources SET source_status=?,last_checked_at_utc=?,last_error=? WHERE source_id=?",("STALE" if row[1] else "ERROR",checked,str(exc)[:1000],row[0]))
                            else:
                                conn.execute("""INSERT INTO bus_sources(source_code,source_name,source_url,source_format,license_name,attribution_text,redistribution_allowed,enabled,last_checked_at_utc,source_status,last_error)
                                VALUES(?,?,?,?,?,?,?,0,?,'ERROR',?)""",(cfg["source_code"],cfg["source_name"],cfg["source_url"],cfg["source_format"],cfg["license_name"],cfg["attribution_text"],int(cfg.get("redistribution_allowed") is True),checked,str(exc)[:1000]))
                        except sqlite3.Error: pass
                    print(f"WARNING: {folder.name}: {exc}",file=sys.stderr)
            conn.commit(); validate(conn); conn.commit(); conn.close(); os.replace(staged,database)
        except Exception:
            conn.rollback(); conn.close(); raise
    final = sqlite3.connect(database); final.row_factory = sqlite3.Row
    try: return {"database":str(database),"manifest":write_manifest(database,final,manifest_path,database_url),"coverage":coverage(final)}
    finally: final.close()

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--input-dir",type=Path,default=DEFAULT_INPUT)
    parser.add_argument("--database",type=Path,default=DEFAULT_DB)
    parser.add_argument("--manifest",type=Path,default=DEFAULT_MANIFEST)
    parser.add_argument("--database-url")
    args = parser.parse_args(); result = build(args.input_dir,args.database,args.manifest,args.database_url)
    print(json.dumps({"database":result["database"],"coverage":result["coverage"],"sha256":result["manifest"]["database"]["sha256"]},indent=2))

if __name__ == "__main__": raise SystemExit(main())
