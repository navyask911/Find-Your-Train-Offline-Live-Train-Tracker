#!/usr/bin/env python3
"""Idempotently apply the parsed eTrain.info 64251-64566 MEMU/EMU routes."""
from __future__ import annotations
import argparse,json,re,sqlite3
from pathlib import Path
from typing import Any
DEFAULT=Path(__file__).resolve().parent/"data"/"etrain_memu_batch_64251_64566_patch.json"
PATCH_ID="ETRAIN_MEMU_64251_64566_2027-01-01"
NAME="etrain_memu_batch_64251_64566_patch"
BITS={"MON":1,"TUE":2,"WED":4,"THU":8,"FRI":16,"SAT":32,"SUN":64}
CLOCK=re.compile(r"^(?:[01]\d|2[0-3]):[0-5]\d$")
def absolute(value:str|None,day:int)->int|None:
 if value is None:return None
 if not isinstance(value,str) or not CLOCK.fullmatch(value) or day<1:raise ValueError(f"Invalid time/day {value!r}/{day!r}")
 h,m=(int(x) for x in value.split(":"));return(day-1)*1440+h*60+m
def stop_minutes(number:str,s:dict[str,Any])->tuple[int,int]:
 ad,dd=s.get("arrival_day"),s.get("departure_day")
 if not isinstance(ad,int) or isinstance(ad,bool) or ad<1 or not isinstance(dd,int) or isinstance(dd,bool) or dd<1:raise ValueError(f"{number}: invalid day")
 a=absolute(s.get("arrival_time"),ad);d=absolute(s.get("departure_time"),dd)
 if a is None and d is None:raise ValueError(f"{number}: stop has no timing")
 if a is None:a=d
 if d is None:d=a
 if d<a or s.get("halt_min")!=d-a:raise ValueError(f"{number}: halt/day inconsistency")
 return int(a),int(d)
def counts(c:sqlite3.Connection)->dict[str,int]:
 return {"stations":c.execute("SELECT COUNT(*) FROM stations").fetchone()[0],"trains":c.execute("SELECT COUNT(*) FROM trains").fetchone()[0],"core_schedule_rows":c.execute("SELECT COUNT(*) FROM schedules").fetchone()[0],"train_aliases":c.execute("SELECT COUNT(*) FROM train_aliases").fetchone()[0],"supplemental_stop_details":c.execute("SELECT COUNT(*) FROM schedule_supplemental_details").fetchone()[0]}
def load_and_validate_patch(path:Path=DEFAULT)->dict[str,Any]:
 p=json.loads(path.read_text(encoding="utf-8"));ts=p.get("trains")
 if p.get("schema_version")!="1.0" or p.get("patch_name")!=NAME or p.get("missing_train_numbers")!=[] or not isinstance(ts,list) or len(ts)!=99 or p.get("train_count")!=99:raise ValueError("Expected 99 unique eTrain records")
 nos=set();keys=set();total=0
 for t in ts:
  no=t.get("train_no")
  if not isinstance(no,str) or not re.fullmatch(r"\d{5}",no) or no in nos:raise ValueError(f"Invalid/duplicate train number {no!r}")
  nos.add(no);days=t.get("running_days_source","").upper().split()
  expected=127 if days==["DAILY"] else sum(BITS[x] for x in days) if days and all(x in BITS for x in days) and len(set(days))==len(days) else -1
  if t.get("days_of_run_mask")!=expected:raise ValueError(f"{no}: run mask not faithful to source")
  ss=t.get("stops")
  if not isinstance(ss,list) or len(ss)<2 or t.get("origin_code")!=ss[0].get("station_code") or t.get("destination_code")!=ss[-1].get("station_code"):raise ValueError(f"{no}: route endpoints invalid")
  prev=None;prev_dist=-1.0
  for i,s in enumerate(ss,1):
   total+=1
   if s.get("stop_sequence")!=i:raise ValueError(f"{no}: sequence gap at {i}")
   code=str(s.get("station_code") or "").strip().upper();key=(no,code,i)
   if not code or key in keys:raise ValueError(f"Duplicate/empty stop key {key}")
   keys.add(key)
   if not isinstance(s.get("station_name"),str) or not s["station_name"].strip():raise ValueError(f"{no}/{code}: name missing")
   if s.get("day")!=s.get("arrival_day"):raise ValueError(f"{no}/{code}: day mismatch")
   distance=s.get("distance_km")
   if not isinstance(distance,(int,float)) or isinstance(distance,bool) or distance<prev_dist:raise ValueError(f"{no}/{code}: distance invalid")
   prev_dist=float(distance);a,d=stop_minutes(no,s)
   if prev is not None and a<prev:raise ValueError(f"{no}/{code}: times run backwards")
   prev=d
  if ss[0].get("arrival_time") is not None or ss[-1].get("departure_time") is not None:raise ValueError(f"{no}: source/terminus time must be null")
 if total!=1621 or p.get("stop_count")!=1621:raise ValueError(f"Expected 1621 stops, got {total}")
 return p
def add_col(c:sqlite3.Connection,table:str,col:str,kind:str)->None:
 present={r[1] for r in c.execute(f"PRAGMA table_info({table})")}
 if col not in present:c.execute(f"ALTER TABLE {table} ADD COLUMN {col} {kind}")
def ensure_schema(c:sqlite3.Connection)->None:
 for col in ("train_no_text","notes","coach_composition_json","running_days_source","available_classes_source"):add_col(c,"train_supplemental_metadata",col,"TEXT")
 for col in ("arrival_day","departure_day"):add_col(c,"schedule_supplemental_details",col,"INTEGER")
def apply_patch(database:Path,patch_path:Path=DEFAULT)->dict[str,Any]:
 p=load_and_validate_patch(patch_path);c=sqlite3.connect(str(database))
 try:
  required={"stations","trains","schedules","train_aliases","train_supplemental_metadata","schedule_supplemental_details"}
  tables={r[0] for r in c.execute("SELECT name FROM sqlite_master WHERE type='table'")}
  if required-tables:raise RuntimeError(f"Missing tables: {sorted(required-tables)}")
  before=counts(c);station_ids={str(code).strip().upper():int(sid) for sid,code in c.execute("SELECT id,code FROM stations")}
  ensure_schema(c);inserted=updated=core=supp=0;unmapped={}
  with c:
   for t in sorted(p["trains"],key=lambda x:x["train_no"]):
    txt=t["train_no"];num=int(txt)
    alias=c.execute("SELECT alias_train_no,canonical_train_no FROM train_aliases WHERE alias_train_no=? OR canonical_train_no=? LIMIT 1",(num,num)).fetchone()
    if alias:raise ValueError(f"{txt} participates in alias {alias}")
    if c.execute("SELECT 1 FROM trains WHERE train_no=?",(num,)).fetchone():updated+=1
    else:inserted+=1
    c.execute("""INSERT INTO trains(train_no,name,run_days,type,previous_train_no) VALUES(?,?,?,?,NULL)
      ON CONFLICT(train_no) DO UPDATE SET name=excluded.name,run_days=excluded.run_days,type=excluded.type,previous_train_no=NULL""",
      (num,t["train_name"],t["days_of_run_mask"],t["train_type"]))
    c.execute("""INSERT INTO train_supplemental_metadata(train_no,fare_type,zone,classes_json,arp_days,source_patch_id,train_no_text,notes,coach_composition_json,running_days_source,available_classes_source)
      VALUES(?,?,?,?,?,?,?,?,?,?,?) ON CONFLICT(train_no) DO UPDATE SET fare_type=excluded.fare_type,zone=excluded.zone,classes_json=excluded.classes_json,arp_days=excluded.arp_days,
      source_patch_id=excluded.source_patch_id,train_no_text=excluded.train_no_text,notes=excluded.notes,coach_composition_json=excluded.coach_composition_json,
      running_days_source=excluded.running_days_source,available_classes_source=excluded.available_classes_source""",
      (num,t.get("fare_type"),t["zone"],json.dumps(t["classes"],ensure_ascii=False),t["arp_days"],PATCH_ID,txt,t.get("notes"),
       None if t.get("coach_composition") is None else json.dumps(t["coach_composition"],ensure_ascii=False),t["running_days_source"],t["available_classes"]))
    c.execute("DELETE FROM schedules WHERE train_no=?",(num,));c.execute("DELETE FROM schedule_supplemental_details WHERE train_no=?",(num,))
    for s in t["stops"]:
     code=s["station_code"].strip().upper();a,d=stop_minutes(txt,s);platform=None if s.get("platform") is None else str(s["platform"])
     c.execute("""INSERT INTO schedule_supplemental_details(train_no,station_code,stop_sequence,station_name,arrival_time,departure_time,arrival_min,departure_min,halt_min,distance_km,day,arrival_day,departure_day,platform,source_patch_id)
      VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)""",
      (num,code,s["stop_sequence"],s["station_name"].strip(),s.get("arrival_time"),s.get("departure_time"),a,d,s["halt_min"],float(s["distance_km"]),s["arrival_day"],s["arrival_day"],s["departure_day"],platform,PATCH_ID))
     supp+=1;sid=station_ids.get(code)
     if sid is None:unmapped[code]=s["station_name"].strip();continue
     c.execute("INSERT INTO schedules(train_no,station_id,stop_seq,arrival_min,departure_min,distance_km,platform_hint) VALUES(?,?,?,?,?,?,?)",
       (num,sid,s["stop_sequence"],a,d,float(s["distance_km"]),platform));core+=1
  duplicates=c.execute("""SELECT COUNT(*) FROM (SELECT train_no,station_code,stop_sequence FROM schedule_supplemental_details WHERE source_patch_id=? GROUP BY train_no,station_code,stop_sequence HAVING COUNT(*)>1)""",(PATCH_ID,)).fetchone()[0]
  if duplicates:raise sqlite3.IntegrityError("Duplicate train/stoppage keys")
  for t in p["trains"]:
   row=c.execute("SELECT COUNT(*),MIN(stop_sequence),MAX(stop_sequence) FROM schedule_supplemental_details WHERE train_no=? AND source_patch_id=?",(int(t["train_no"]),PATCH_ID)).fetchone()
   if row!=(len(t["stops"]),1,len(t["stops"])):raise sqlite3.IntegrityError(f"{t['train_no']}: stored sequence invalid {row}")
  after=counts(c)
  if before["stations"]!=after["stations"] or before["train_aliases"]!=after["train_aliases"]:raise sqlite3.IntegrityError("Station directory or alias rows changed")
  quick=c.execute("PRAGMA quick_check").fetchone()[0]
  if quick!="ok":raise sqlite3.DatabaseError(quick)
  return {"before":before,"after":after,"patch_name":NAME,"unique_trains":len(p["trains"]),"trains_inserted":inserted,"trains_updated":updated,
   "trains_inserted_or_upserted":inserted+updated,"stoppages_added":supp,"supplemental_stop_rows_preserved":supp,"core_schedule_rows_added":core,
   "unmapped_station_stop_count":sum(1 for t in p["trains"] for s in t["stops"] if s["station_code"] not in station_ids),
   "unmapped_station_codes":sorted(unmapped),"unmapped_station_names":unmapped,"coach_compositions_stored":sum(t.get("coach_composition") is not None for t in p["trains"]),
   "duplicate_train_stoppage_keys":duplicates,"stop_sequences_contiguous":True,"station_directory_unchanged":before["stations"]==after["stations"],
   "train_aliases_unchanged":before["train_aliases"]==after["train_aliases"],"train_numbers_text_preserved":True,"sqlite_quick_check":quick}
 finally:c.close()
def main()->int:
 parser=argparse.ArgumentParser(description=__doc__);parser.add_argument("--database",type=Path,required=True);parser.add_argument("--patch",type=Path,default=DEFAULT);parser.add_argument("--report",type=Path,default=None);args=parser.parse_args()
 result=apply_patch(args.database,args.patch);output=json.dumps(result,ensure_ascii=False,indent=2);print(output)
 if args.report:args.report.parent.mkdir(parents=True,exist_ok=True);args.report.write_text(output+"\n",encoding="utf-8")
 return 0
if __name__=="__main__":raise SystemExit(main())
