#!/usr/bin/env python3
"""Generate the structured patch from the exact eTrain.info text export."""
from __future__ import annotations
import json,re
from pathlib import Path
from typing import Any
ROOT=Path(__file__).resolve().parent
SOURCE=ROOT/"data"/"etrain_memu_batch_64251_64566_source.txt"
OUTPUT=ROOT/"data"/"etrain_memu_batch_64251_64566_patch.json"
NAME="etrain_memu_batch_64251_64566_patch"
BITS={"MON":1,"TUE":2,"WED":4,"THU":8,"FRI":16,"SAT":32,"SUN":64}
HEADER=re.compile(r"^([^\t\r\n]+?)\s+\((\d{5})\)$")
DISTANCE=re.compile(r"^(\d+(?:\.\d+)?)\s*kmsPlatform:\s*(.*?)\s*$")
CLOCK=re.compile(r"^(\d{2}:\d{2}) \(Day (\d+)\)$")
SOURCE_MARKER=re.compile(r"^Source \(Day (\d+)\)$")
DEST_MARKER=re.compile(r"^Destination \(Day (\d+)\)$")
COACH=re.compile(r"^(?:GN|GRD|ENG|GEN|UR|GS|SL|S|D)\d*$",re.I)
def mask(raw:str)->int:
 d=raw.strip().upper().split()
 if d==["DAILY"]:return 127
 if not d or any(x not in BITS for x in d) or len(set(d))!=len(d):raise ValueError(f"Bad Running Days {raw!r}")
 return sum(BITS[x] for x in d)
def event(raw:str,kind:str)->dict[str,Any]:
 v=raw.strip();m=(SOURCE_MARKER if kind=="source" else DEST_MARKER).fullmatch(v)
 if m:return {"time":None,"day":int(m.group(1)),"marker":True}
 t=CLOCK.fullmatch(v)
 if t:return {"time":t.group(1),"day":int(t.group(2)),"marker":False}
 raise ValueError(f"Bad {kind} event {v!r}")
def minute(value:str|None,day:int)->int|None:
 if value is None:return None
 h,m=(int(x) for x in value.split(":"))
 if not(0<=h<24 and 0<=m<60) or day<1:raise ValueError("Bad HH:MM/day")
 return(day-1)*1440+h*60+m
def parse()->dict[str,Any]:
 lines=SOURCE.read_text(encoding="utf-8").replace("\r\n","\n").replace("\r","\n").splitlines()
 heads=[]
 for i,line in enumerate(lines):
  m=HEADER.fullmatch(line.rstrip())
  if m:heads.append((i,m.group(1).strip(),m.group(2)))
 by_no={}
 for k,(start,name,no) in enumerate(heads):
  b=lines[start:(heads[k+1][0] if k+1<len(heads) else len(lines))]
  route_line=next((x for x in b if "\t" in x and re.search(r"\s+to\s+",x)),"")
  route=re.match(r"^(.+?)\s+to\s+(.+?)\t",route_line)
  running=next((x for x in b if x.startswith("Running Days:")),"")
  classes_line=next((x for x in b if x.startswith("Available Classes:")),"")
  type_line=next((x for x in b if x.startswith("Type:")),"")
  ui=next((i for i,x in enumerate(b) if x.startswith("Train ScheduleRunning")),-1)
  if not route or not running or not classes_line or not type_line or ui<0:raise ValueError(f"{no}: header incomplete")
  meta=re.fullmatch(r"Type:\s*([^\t]+)\tZone:\s*([^\t]+)\tARP:\s*(\d+)\s+Days\s*",type_line)
  if not meta:raise ValueError(f"{no}: Type/Zone/ARP malformed")
  raw_days=running.removeprefix("Running Days:").strip()
  run_mask=mask(raw_days);available=classes_line.removeprefix("Available Classes:").strip()
  coaches=[x.strip() for x in b[:ui] if COACH.fullmatch(x.strip())]
  body=b[ui:];stops=[];i=0
  while i<len(body):
   if not re.fullmatch(r"\d+",body[i].strip()):i+=1;continue
   seq=int(body[i].strip());code=body[i+1].strip() if i+1<len(body) else ""
   if not re.fullmatch(r"[A-Z0-9]{2,8}",code):i+=1;continue
   row=i+2
   while row<len(body) and not body[row].strip():row+=1
   if row+5>=len(body):raise ValueError(f"{no} stop {seq}: truncated")
   station=body[row].strip();dist=DISTANCE.fullmatch(body[row+1])
   if not station or not dist or body[row+2]!="A" or body[row+3]!="D":raise ValueError(f"{no} stop {seq}: malformed row")
   a=event(body[row+4],"source");d=event(body[row+5],"destination")
   if a["marker"] and seq!=1:raise ValueError(f"{no}: source marker not at origin")
   arrival=minute(a["time"],a["day"]);departure=minute(d["time"],d["day"])
   effective_arrival=arrival if arrival is not None else departure
   effective_departure=departure if departure is not None else arrival
   halt=effective_departure-effective_arrival
   if halt<0:raise ValueError(f"{no} stop {seq}: negative halt")
   km=float(dist.group(1))
   stops.append({"stop_sequence":seq,"station_code":code,"station_name":station,"arrival_time":a["time"],"departure_time":d["time"],"arrival_day":a["day"],"departure_day":d["day"],"halt_min":halt,"distance_km":int(km) if km.is_integer() else km,"day":a["day"],"platform":dist.group(2).strip() or None})
   i=row+6
  if len(stops)<2 or any(s["stop_sequence"]!=i for i,s in enumerate(stops,1)):raise ValueError(f"{no}: stop sequence invalid")
  if stops[0]["arrival_time"] is not None or stops[-1]["departure_time"] is not None:raise ValueError(f"{no}: origin/terminus must remain null")
  previous=None;distance=-1.0
  for s in stops:
   arr=minute(s["arrival_time"],s["arrival_day"]);dep=minute(s["departure_time"],s["departure_day"])
   effective_arr=arr if arr is not None else dep
   effective_dep=dep if dep is not None else arr
   if previous is not None and effective_arr<previous:raise ValueError(f"{no}/{s['station_code']}: time order invalid")
   if float(s["distance_km"])<distance:raise ValueError(f"{no}/{s['station_code']}: distance order invalid")
   previous=effective_dep;distance=float(s["distance_km"])
  first,last=stops[0],stops[-1]
  start_min=minute(first["departure_time"],first["departure_day"]);end_min=minute(last["arrival_time"],last["arrival_day"])
  record={"train_no":no,"train_name":name,"train_type":meta.group(1).strip(),"fare_type":None,"zone":meta.group(2).strip(),"origin_code":first["station_code"],"destination_code":last["station_code"],"departure_time":first["departure_time"],"arrival_time":last["arrival_time"],"duration_minutes":end_min-start_min,"distance_km":last["distance_km"],"days_of_run_mask":run_mask,"running_days_source":raw_days,"classes":["GN"] if available.upper()=="UNRESERVED" else [available],"available_classes":available,"arp_days":int(meta.group(3)),"coach_composition":coaches or None,"notes":None,"source_route_label":route_line.split("\t",1)[0].strip(),"stops":stops}
  if no in by_no and by_no[no]!=record:raise ValueError(f"{no}: conflicting duplicate")
  by_no.setdefault(no,record)
 trains=[by_no[n] for n in sorted(by_no)];total=sum(len(x["stops"]) for x in trains)
 if len(heads)!=99 or len(trains)!=99 or total!=1621:raise ValueError(f"Expected 99 trains/1621 stops; got {len(heads)}/{len(trains)}/{total}")
 return {"schema_version":"1.0","patch_name":NAME,"generated_at":"2027-01-01","train_count":len(trains),"stop_count":total,"missing_train_numbers":[],"source_file":SOURCE.name,"trains":trains}
def main()->int:
 p=parse();OUTPUT.write_text(json.dumps(p,ensure_ascii=False,indent=2)+"\n",encoding="utf-8")
 print(json.dumps({"unique_trains":p["train_count"],"stoppages":p["stop_count"],"coach_compositions":sum(t["coach_composition"] is not None for t in p["trains"])},sort_keys=True));return 0
if __name__=="__main__":raise SystemExit(main())
