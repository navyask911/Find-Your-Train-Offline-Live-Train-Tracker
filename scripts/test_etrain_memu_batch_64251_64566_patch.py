#!/usr/bin/env python3
"""Regression suite for imported eTrain.info 64251-64566 MEMU/EMU schedules."""
from __future__ import annotations
import json,shutil,sqlite3,tempfile,unittest
from pathlib import Path
from apply_etrain_memu_batch_64251_64566_patch import apply_patch,load_and_validate_patch
ROOT=Path(__file__).resolve().parents[1]
PATCH=ROOT/"scripts"/"data"/"etrain_memu_batch_64251_64566_patch.json"
DB=ROOT/"android"/"app"/"src"/"main"/"assets"/"timetable.db"
PATCH_ID="ETRAIN_MEMU_64251_64566_2027-01-01"
class EtrainScheduleTests(unittest.TestCase):
 def test_parsed_records_and_day_fields(self):
  p=load_and_validate_patch(PATCH);self.assertEqual((p["train_count"],p["stop_count"]),(99,1621))
  t={x["train_no"]:x for x in p["trains"]}
  self.assertEqual(t["64251"]["train_name"],"LJN CNB MEMU");self.assertEqual((t["64251"]["origin_code"],t["64251"]["destination_code"]),("LJN","CNB"))
  self.assertEqual(t["64251"]["classes"],["GN"]);self.assertEqual(t["64251"]["available_classes"],"UNRESERVED")
  self.assertEqual(t["64252"]["coach_composition"],["GN2","GN3","GN4","GN5","GN6","GN7","GN8","GN9","GN"])
  self.assertEqual(sum(x["coach_composition"] is not None for x in p["trains"]),41)
  for n in ("64431","64469","64470"):self.assertEqual((t[n]["running_days_source"],t[n]["days_of_run_mask"]),("MON TUE WED THU FRI",31))
  self.assertEqual((t["64496"]["running_days_source"],t["64496"]["days_of_run_mask"]),("SUN MON TUE WED THU FRI",95))
  over=[n for n,x in t.items() if any(s["arrival_day"]==2 or s["departure_day"]==2 for s in x["stops"])]
  self.assertEqual(over,["64254","64257","64483","64564","64565"])
  s=t["64257"]["stops"][12];self.assertEqual((s["station_code"],s["arrival_time"],s["departure_time"],s["arrival_day"],s["departure_day"]),("CNB","23:55","00:05",1,2))
 def test_sql_import_quickcheck_unmapped_and_idempotence(self):
  self.assertTrue(DB.is_file(),f"Missing {DB}")
  with tempfile.TemporaryDirectory(prefix="fytt-etrain-") as tmp:
   staged=Path(tmp)/"timetable.db";shutil.copy2(DB,staged)
   with sqlite3.connect(staged) as c:stations=c.execute("SELECT COUNT(*) FROM stations").fetchone()[0];aliases=c.execute("SELECT COUNT(*) FROM train_aliases").fetchone()[0]
   first=apply_patch(staged,PATCH);self.assertEqual(first["stoppages_added"],1621);self.assertEqual(first["coach_compositions_stored"],41)
   self.assertEqual(first["duplicate_train_stoppage_keys"],0);self.assertTrue(first["stop_sequences_contiguous"]);self.assertTrue(first["station_directory_unchanged"]);self.assertTrue(first["train_aliases_unchanged"]);self.assertEqual(first["sqlite_quick_check"],"ok")
   with sqlite3.connect(staged) as c:
    self.assertEqual(c.execute("SELECT COUNT(*) FROM stations").fetchone()[0],stations);self.assertEqual(c.execute("SELECT COUNT(*) FROM train_aliases").fetchone()[0],aliases)
    self.assertEqual(c.execute("SELECT COUNT(*) FROM schedule_supplemental_details WHERE source_patch_id=?",(PATCH_ID,)).fetchone()[0],1621)
    self.assertEqual(c.execute("SELECT COUNT(*) FROM train_supplemental_metadata WHERE source_patch_id=?",(PATCH_ID,)).fetchone()[0],99)
    row=c.execute("SELECT arrival_time,departure_time,arrival_day,departure_day,arrival_min,departure_min FROM schedule_supplemental_details WHERE train_no=64257 AND station_code='CNB' AND stop_sequence=13").fetchone()
    self.assertEqual(row[:4],("23:55","00:05",1,2));self.assertEqual(row[5]-row[4],10)
    coach=c.execute("SELECT coach_composition_json FROM train_supplemental_metadata WHERE train_no=64252").fetchone()[0];self.assertEqual(json.loads(coach)[-1],"GN")
    self.assertEqual(c.execute("SELECT running_days_source,available_classes_source FROM train_supplemental_metadata WHERE train_no=64496").fetchone(),("SUN MON TUE WED THU FRI","UNRESERVED"))
    before=(c.execute("SELECT COUNT(*) FROM trains").fetchone()[0],c.execute("SELECT COUNT(*) FROM schedules").fetchone()[0],c.execute("SELECT COUNT(*) FROM schedule_supplemental_details").fetchone()[0])
    self.assertEqual(c.execute("SELECT COUNT(*) FROM (SELECT train_no,station_code,stop_sequence FROM schedule_supplemental_details WHERE source_patch_id=? GROUP BY train_no,station_code,stop_sequence HAVING COUNT(*)>1)",(PATCH_ID,)).fetchone()[0],0)
    for x in load_and_validate_patch(PATCH)["trains"]:
     row=c.execute("SELECT COUNT(*),MIN(stop_sequence),MAX(stop_sequence) FROM schedule_supplemental_details WHERE train_no=? AND source_patch_id=?",(int(x["train_no"]),PATCH_ID)).fetchone()
     self.assertEqual(row,(len(x["stops"]),1,len(x["stops"])))
   second=apply_patch(staged,PATCH);self.assertEqual(second["sqlite_quick_check"],"ok")
   with sqlite3.connect(staged) as c:
    after=(c.execute("SELECT COUNT(*) FROM trains").fetchone()[0],c.execute("SELECT COUNT(*) FROM schedules").fetchone()[0],c.execute("SELECT COUNT(*) FROM schedule_supplemental_details").fetchone()[0])
    self.assertEqual(after,before);self.assertEqual(c.execute("PRAGMA quick_check").fetchone()[0],"ok")
if __name__=="__main__":unittest.main()
