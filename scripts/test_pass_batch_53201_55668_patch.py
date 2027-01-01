#!/usr/bin/env python3
"""Regression tests for the 53201-55668 and parsed eTrain passenger timetable batches."""
from __future__ import annotations
import json
import shutil
import sqlite3
import tempfile
import unittest
from pathlib import Path
from apply_pass_batch_53201_55668_patch import (
    DEFAULT_PATCH, PATCH_ID, apply_patch, audit_train_numbers, load_and_validate_patch,
)
ROOT = Path(__file__).resolve().parents[1]
DATABASE = ROOT / "android/app/src/main/assets/timetable.db"
AUDIT_FIXTURE = ROOT / "datasets/passenger_memu_special_53201_55668_750.json"
BATCH3_PATH = ROOT / "scripts/data/etrain_manual_schedules_53241_54789.json"
BATCH3_NUMBERS = ["53376","53408","53435","53436","53479","53480","53486","53488","53489","53495","53496","53497","53498","53515","53516","53523","53524","53525","53526","53555","53556","54010","54019","54191","54194","54201","54202","54214","54338","54423","54424","54610","54652","54761","54762","54763","54764","54767","54768","54789"]
BATCH4_PATH = ROOT / "scripts/data/etrain_manual_schedules_54790_55171.json"
BATCH4_NUMBERS = ["54790","54825","54835","54836","54879","54880","55051","55052","55055","55056","55059","55060","55061","55062","55063","55064","55065","55066","55067","55068","55073","55074","55075","55076","55079","55080","55081","55082","55083","55084","55085","55086","55087","55089","55090","55093","55094","55096","55098","55105","55106","55141","55163","55164","55165","55166","55169","55170","55171"]
BATCH5_PATH = ROOT / "scripts/data/etrain_manual_schedules_54826_55666.json"
BATCH5_NUMBERS = ["54826","55172","55173","55174","55175","55176","55177","55178","55179","55180","55181","55182","55183","55184","55223","55224","55336","55340","55344","55345","55346","55350","55351","55352","55353","55355","55356","55357","55358","55359","55360","55361","55362","55363","55364","55365","55366","55369","55371","55372","55374","55375","55377","55378","55422","55465","55523","55524","55533","55550","55563","55564","55571","55572","55579","55580","55581","55582","55583","55584","55585","55586","55587","55588","55601","55602","55605","55606","55619","55620","55661","55662","55666"]

class EtrainPassengerImportTests(unittest.TestCase):
    def test_patch_dedup_counts_metadata_and_running_days(self):
        patch = load_and_validate_patch(DEFAULT_PATCH)
        self.assertEqual((patch["train_count"],patch["stop_count"],len(patch["missing_train_numbers"])),(223,3813,0))
        self.assertEqual(patch["missing_train_numbers"],[])
        self.assertEqual(len(patch["missing_train_numbers"]),len(set(patch["missing_train_numbers"])))
        all_numbers=[t["train_no"] for t in patch["trains"]]
        self.assertEqual(len(all_numbers),len(set(all_numbers)))
        stop_keys=[(t["train_no"],s["station_code"],s["stop_sequence"]) for t in patch["trains"] for s in t["stops"]]
        self.assertEqual((len(stop_keys),len(set(stop_keys))),(3813,3813))
        self.assertEqual(patch["source_input_summary"],{
            "input_train_heading_count":174,"distinct_train_numbers":172,
            "already_imported_train_numbers_upserted":10,"new_train_numbers":162,"parse_failed_rows":0,
        })
        self.assertEqual(patch["parse_failed_rows"],[])
        self.assertEqual(patch["batch_3_verification"]["checked_train_numbers"],BATCH3_NUMBERS)
        self.assertEqual(patch["batch_3_verification"]["added_train_numbers"],BATCH3_NUMBERS)
        self.assertEqual(patch["batch_3_verification"]["stop_count"],702)
        raw=json.loads(BATCH3_PATH.read_text(encoding="utf-8"))
        self.assertEqual((raw["unique_train_count"],raw["stop_count"]),(40,702))
        self.assertEqual(sorted(t["train_no"] for t in raw["trains"]),BATCH3_NUMBERS)
        by_number={t["train_no"]:t for t in patch["trains"]}
        expected_masks={"54338":118,"53515":119,"53516":119,"53555":63,"53556":63,"54201":32,"54202":32,"53369":63}
        for number,mask in expected_masks.items():
            self.assertEqual(by_number[number]["days_of_run_mask"],mask)
        self.assertTrue(all(by_number[n]["days_of_run_mask"]==127 for n in BATCH3_NUMBERS if n not in expected_masks))
        self.assertEqual(by_number["54789"]["coach_composition"],"ENG1,GRD2,GN3,GN4,GN5,GN6,GN7,GN8,GN9,GN10,GRD")
        self.assertEqual(by_number["53261"]["coach_composition"],"ENG1,GRD2,GN3,GN4,GN5,GN6,GN7,GN8,GN9,GN10,GN11,GN12,GN13,GN14,GN15,GN16,GN17,GN18,GN19,GN20,GN21,GN22,GN23,GN24,GRD")
        self.assertEqual(by_number["53262"]["coach_composition"],"ENG1,GRD2,GN3,GN4,GN5,GN6,GN7,GN8,GN9,GN10,GN11,GN12,GN13,GN14,GN15,GN16,GN17,GN18,GN19,GN20,GN21,GN22,GN23,GN24,GRD")
        self.assertEqual(by_number["53357"]["coach_composition"],"ENG1,GRD2,GN3,GN4,GN5,GN6,GN7,GN8,GN9,GN10,GN11,GN12,GRD")
        for number in BATCH3_NUMBERS:
            train=by_number[number]
            self.assertEqual(train["train_type"],"Passenger")
            self.assertIn(train["zone"],{"NWR","NR","ER","ECR"})
            self.assertEqual(train["available_classes"],"UNRESERVED")
            self.assertEqual(train["classes"],["UNRESERVED"])
            self.assertEqual(train["arp_days"],60)
            self.assertEqual(train["source_station_code"],train["stops"][0]["station_code"])
            self.assertEqual(train["destination_station_code"],train["stops"][-1]["station_code"])
            self.assertTrue(train["train_name"].strip())
            for seq,stop in enumerate(train["stops"],1):
                self.assertEqual(stop["stop_sequence"],seq)
                self.assertEqual(stop["stop_no"],seq)
                self.assertTrue(stop["station_name"].strip())
                self.assertEqual(stop["arrival_day"],1 if stop["arrival_time"] is not None else None)
                self.assertEqual(stop["departure_day"],1 if stop["departure_time"] is not None else None)
            self.assertIsNone(train["stops"][0]["arrival_time"])
            self.assertIsNone(train["stops"][-1]["departure_time"])

        raw4=json.loads(BATCH4_PATH.read_text(encoding="utf-8"))
        self.assertEqual((raw4["unique_train_count"],raw4["stop_count"]),(49,1004))
        self.assertEqual(sorted(raw4["train_numbers"]),BATCH4_NUMBERS)
        self.assertEqual(sorted(t["train_no"] for t in raw4["trains"]),BATCH4_NUMBERS)
        self.assertEqual(patch["batch_4_verification"]["checked_train_numbers"],BATCH4_NUMBERS)
        self.assertEqual(patch["batch_4_verification"]["added_train_numbers"],BATCH4_NUMBERS)
        self.assertEqual(patch["batch_4_verification"]["stop_count"],1004)
        for number in BATCH4_NUMBERS:
            train=by_number[number]
            self.assertEqual(train["days_of_run_mask"],127)
            self.assertEqual(train["classes"],["GN"])
            self.assertEqual(train["available_classes"],"UNRESERVED")
            self.assertEqual(train["arp_days"],60)
            self.assertEqual(train["zone"],"NWR" if number in {"54790","54825","54835","54836","54879","54880"} else ("ECR" if number=="55080" else "NER"))
            self.assertEqual(train["source_station_code"],train["stops"][0]["station_code"])
            self.assertEqual(train["destination_station_code"],train["stops"][-1]["station_code"])
        overnight={"55061","55062","55085","55098","55163","55164"}
        for number in overnight:
            train=by_number[number]
            self.assertEqual(train["stops"][-1]["arrival_day"],2)
            self.assertEqual(train["stops"][-1]["day"],2)
        for number,sequence in (("55164",8),("55163",3),("55098",5),("55085",38),("55062",31),("55061",5)):
            stop=by_number[number]["stops"][sequence-1]
            self.assertEqual((stop["arrival_day"],stop["departure_day"]),(2,2))
        self.assertIsNone(by_number["55098"]["coach_composition"])
        self.assertEqual(by_number["54790"]["coach_composition"],"ENG1,GRD2,GN3,GN4,GN5,GN6,GN7,GN8,GN9,GN10,GRD")
        self.assertEqual(by_number["55164"]["coach_composition"],"ENG1,GRD2,GN3,GN4,GN5,GN6,GN7,GN8,GN9,GN10,GN")

        raw5=json.loads(BATCH5_PATH.read_text(encoding="utf-8"))
        self.assertEqual(raw5["input_train_heading_count"],75)
        self.assertEqual((raw5["unique_train_count"],raw5["stop_count"]),(73,1029))
        self.assertEqual(sorted(raw5["train_numbers"]),BATCH5_NUMBERS)
        self.assertEqual(sorted(t["train_no"] for t in raw5["trains"]),BATCH5_NUMBERS)
        self.assertEqual(patch["batch_5_verification"]["checked_train_numbers"],BATCH5_NUMBERS)
        self.assertEqual(patch["batch_5_verification"]["added_train_numbers"],BATCH5_NUMBERS)
        self.assertEqual(patch["batch_5_verification"]["stop_count"],1029)
        self.assertEqual(raw5["train_numbers"].count("54826"),1)
        self.assertEqual(raw5["train_numbers"].count("55363"),1)
        self.assertEqual(sum(1 for t in raw5["trains"] if t.get("coach_composition")),49)
        batch5={t["train_no"]:t for t in raw5["trains"]}
        expected_masks={"55181":63,"55182":63,"55183":63,"55184":63,
                        "55601":112,"55602":97,"55605":10,"55606":20,
                        "55661":95,"55662":95}
        expected_days={"55181":"MON TUE WED THU FRI SAT","55182":"MON TUE WED THU FRI SAT",
                       "55183":"MON TUE WED THU FRI SAT","55184":"MON TUE WED THU FRI SAT",
                       "55601":"SUN FRI SAT","55602":"SUN MON SAT","55605":"TUE THU",
                       "55606":"WED FRI","55661":"SUN MON TUE WED THU SAT",
                       "55662":"SUN MON TUE WED THU SAT"}
        for number in BATCH5_NUMBERS:
            train=batch5[number]
            self.assertEqual(train["train_type"],"Passenger")
            self.assertEqual(train["classes"],["GN"])
            self.assertEqual(train["available_classes"],"UNRESERVED")
            self.assertEqual(train["arp_days"],60)
            self.assertEqual(train["days_of_run_mask"],expected_masks.get(number,127))
            self.assertEqual(train["running_days"],expected_days.get(number,"Daily"))
            self.assertEqual(train["origin_code"],train["stops"][0]["station_code"])
            self.assertEqual(train["destination_code"],train["stops"][-1]["station_code"])
            self.assertEqual(train["stops"][0]["arrival_time"],None)
            self.assertEqual(train["stops"][-1]["departure_time"],None)
            self.assertEqual([s["stop_sequence"] for s in train["stops"]],list(range(1,len(train["stops"])+1)))
        self.assertEqual(batch5["55369"]["zone"],None)
        self.assertEqual(batch5["54826"]["zone"],"NWR")
        self.assertEqual(batch5["55223"]["zone"],"NFR")
        self.assertEqual(batch5["55224"]["zone"],"ECR")
        self.assertEqual(batch5["55422"]["zone"],"NFR")
        self.assertEqual(batch5["55523"]["zone"],"ECR")
        self.assertEqual(batch5["55666"]["zone"],"NFR")
        self.assertEqual(batch5["54826"]["coach_composition"],"ENG1,GRD2,GN3,GN4,GN5,GN6,GN7,GN8,GN9,GN10,GRD")
        self.assertEqual(batch5["55351"]["coach_composition"],"ENG1,GRD2,GN3,D4,GN5,GN6,GN7,GN8,GN9,GN10,D11,GN12,D13,GN14,GRD15,GN16,GN")
        self.assertIsNone(batch5["55523"]["coach_composition"])
        self.assertEqual(batch5["55336"]["stops"][-1]["arrival_day"],2)
        self.assertEqual(batch5["55336"]["stops"][-1]["day"],2)
        self.assertEqual(batch5["55346"]["stops"][-2]["arrival_day"],2)
        self.assertEqual(batch5["55346"]["stops"][-2]["departure_day"],2)
        self.assertEqual(batch5["55346"]["stops"][-1]["arrival_day"],2)

        train_55362=batch5["55362"]
        self.assertEqual((train_55362["train_name"],train_55362["zone"],train_55362["origin_code"],train_55362["destination_code"]),
                         ("MLN PBE PASS","NER","MLN","PBE"))
        self.assertEqual((train_55362["departure_time"],train_55362["arrival_time"],train_55362["duration_minutes"],train_55362["distance_km"]),
                         ("17:55","20:50",175,67))
        self.assertEqual(train_55362["coach_composition"],"ENG1,GRD2,GN3,GN4,GN5,GN6,GN7,GN8,GN9,GN10,GRD")
        self.assertEqual([(s["station_code"],s["arrival_time"],s["departure_time"],s["distance_km"],s["halt_min"]) for s in train_55362["stops"]],
                         [("MLN",None,"17:55",0,None),("ALNP","18:02","18:03",5,1),("SW","18:10","18:12",9,2),
                          ("KRYA","18:18","18:20",16,2),("DYK","18:33","18:35",23,2),("UDKN","18:50","18:51",27,1),
                          ("PP","18:56","19:00",32,4),("PRSP","19:07","19:08",39,1),("SG","19:13","19:15",43,2),
                          ("SNDY","19:21","19:22",48,1),("MALA","19:53","19:55",55,2),("DYU","20:06","20:07",60,1),
                          ("PBE","20:50",None,67,None)])
        self.assertEqual(train_55362["stops"][-1]["platform"],"4")

        self.assertEqual(set(patch["missing_train_numbers"]),set())
        self.assertEqual(patch["source_input_summary"]["input_train_heading_count"],75+99)
        self.assertEqual(patch["source_input_summary"]["distinct_train_numbers"],73+99)

    def test_transactional_import_preserves_existing_stations_and_is_idempotent(self):
        self.assertTrue(DATABASE.is_file(),f"Missing bundled database {DATABASE}")
        patch=load_and_validate_patch(DEFAULT_PATCH)
        train_ids=[int(t["train_no"]) for t in patch["trains"]]
        placeholders=",".join("?" for _ in train_ids)
        with tempfile.TemporaryDirectory(prefix="etrain-passenger-") as temp:
            staged=Path(temp)/"timetable.db"
            shutil.copy2(DATABASE,staged)
            conn=sqlite3.connect(staged)
            table_names={r[0] for r in conn.execute("SELECT name FROM sqlite_master WHERE type='table'")}
            self.assertIn("coach_layouts",table_names)
            before={table:conn.execute(f"SELECT COUNT(*) FROM {table}").fetchone()[0] for table in
                    ("stations","trains","schedules","train_aliases","schedule_supplemental_details","coach_layouts")}
            existing_train_rows=conn.execute(f"SELECT COUNT(*) FROM trains WHERE train_no IN ({placeholders})",train_ids).fetchone()[0]
            old_core=conn.execute(f"SELECT COUNT(*) FROM schedules WHERE train_no IN ({placeholders})",train_ids).fetchone()[0]
            old_details=conn.execute(f"SELECT COUNT(*) FROM schedule_supplemental_details WHERE train_no IN ({placeholders})",train_ids).fetchone()[0]
            old_coach_numbers={r[0] for r in conn.execute(f"SELECT train_no FROM coach_layouts WHERE train_no IN ({placeholders})",train_ids)}
            old_station_rows={r[0].upper():r[1:] for r in conn.execute("SELECT code,name,lat,lon,id FROM stations")}
            old_station_codes=set(old_station_rows)
            patch_station_codes={s["station_code"] for t in patch["trains"] for s in t["stops"]}
            new_station_codes=patch_station_codes-old_station_codes
            expected_coach_numbers={int(t["train_no"]) for t in patch["trains"] if t.get("coach_composition")}
            conn.close()

            result=apply_patch(staged,DEFAULT_PATCH)
            self.assertEqual(result["sqlite_quick_check"],"ok")
            self.assertEqual(result["unique_trains_processed"],223)
            self.assertEqual(result["trains_inserted"],223-existing_train_rows)
            self.assertEqual(result["trains_updated"],existing_train_rows)
            self.assertEqual(result["new_stations_added"],len(new_station_codes))
            self.assertEqual(result["stoppages_inserted"],3813)
            self.assertEqual(result["core_schedule_rows_inserted"],3813)
            self.assertEqual(result["unmapped_station_stop_rows"],0)
            self.assertEqual(result["unmapped_station_codes"],[])
            self.assertEqual(result["parse_failed_row_count"],0)

            conn=sqlite3.connect(staged)
            after={table:conn.execute(f"SELECT COUNT(*) FROM {table}").fetchone()[0] for table in before}
            self.assertEqual(after["stations"],before["stations"]+len(new_station_codes))
            self.assertEqual(after["trains"],before["trains"]+223-existing_train_rows)
            self.assertEqual(after["schedules"],before["schedules"]-old_core+3813)
            self.assertEqual(after["schedule_supplemental_details"],before["schedule_supplemental_details"]-old_details+3813)
            self.assertEqual(after["train_aliases"],before["train_aliases"])
            new_coaches_added=len(expected_coach_numbers-old_coach_numbers)
            self.assertEqual(after["coach_layouts"],before["coach_layouts"]+new_coaches_added)
            for code,old_row in old_station_rows.items():
                stored=conn.execute("SELECT name,lat,lon,id FROM stations WHERE UPPER(code)=?",(code,)).fetchone()
                self.assertEqual(tuple(stored),tuple(old_row))
            for code in new_station_codes:
                row=conn.execute("SELECT name,lat,lon FROM stations WHERE UPPER(code)=?",(code,)).fetchone()
                self.assertIsNotNone(row)
                self.assertEqual((row[1],row[2]),(0.0,0.0))
            for number,composition in (
                (54789,"ENG1,GRD2,GN3,GN4,GN5,GN6,GN7,GN8,GN9,GN10,GRD"),
                (53261,"ENG1,GRD2,GN3,GN4,GN5,GN6,GN7,GN8,GN9,GN10,GN11,GN12,GN13,GN14,GN15,GN16,GN17,GN18,GN19,GN20,GN21,GN22,GN23,GN24,GRD"),
                (53262,"ENG1,GRD2,GN3,GN4,GN5,GN6,GN7,GN8,GN9,GN10,GN11,GN12,GN13,GN14,GN15,GN16,GN17,GN18,GN19,GN20,GN21,GN22,GN23,GN24,GRD"),
                (53357,"ENG1,GRD2,GN3,GN4,GN5,GN6,GN7,GN8,GN9,GN10,GN11,GN12,GRD"),
            ):
                self.assertEqual(conn.execute("SELECT composition FROM coach_layouts WHERE train_no=?",(number,)).fetchone()[0],composition)
            for train in patch["trains"]:
                number=int(train["train_no"])
                metadata=conn.execute(
                    """SELECT source_station_code,destination_station_code,available_classes,running_days,arp_days,zone
                       FROM train_supplemental_metadata WHERE train_no=?""",(number,)
                ).fetchone()
                self.assertIsNotNone(metadata)
                self.assertEqual(metadata[0],train.get("source_station_code") or train.get("origin_code"))
                self.assertEqual(metadata[1],train.get("destination_station_code") or train.get("destination_code"))
                self.assertEqual(metadata[2],"UNRESERVED")
                self.assertEqual(metadata[3],train.get("running_days") or ("Daily" if train["days_of_run_mask"]==127 else
                    " ".join(day for bit,day in enumerate(("MON","TUE","WED","THU","FRI","SAT","SUN")) if train["days_of_run_mask"] & (1<<bit))))
                self.assertEqual(metadata[4],60)
                self.assertEqual(metadata[5],train["zone"])
                mask=conn.execute("SELECT run_days FROM trains WHERE train_no=?",(number,)).fetchone()[0]
                self.assertEqual(mask,train["days_of_run_mask"])
            self.assertEqual(
                conn.execute("SELECT source_station_code,destination_station_code,available_classes,running_days FROM train_supplemental_metadata WHERE train_no=54789").fetchone(),
                ("RE","BKN","UNRESERVED","Daily")
            )
            self.assertEqual(conn.execute("SELECT arrival_day,departure_day FROM schedule_supplemental_details WHERE train_no=54789 AND stop_sequence=1").fetchone(),(None,1))
            self.assertEqual(conn.execute("SELECT arrival_day,departure_day FROM schedule_supplemental_details WHERE train_no=54789 AND stop_sequence=45").fetchone(),(1,None))
            for number in (55061,55062,55085,55098,55163,55164):
                self.assertEqual(conn.execute("SELECT arrival_day FROM schedule_supplemental_details WHERE train_no=? ORDER BY stop_sequence DESC LIMIT 1",(int(number),)).fetchone()[0],2)
            self.assertEqual(conn.execute("SELECT arrival_day,departure_day FROM schedule_supplemental_details WHERE train_no=55164 AND stop_sequence=8").fetchone(),(2,2))
            self.assertEqual(conn.execute("SELECT composition FROM coach_layouts WHERE train_no=55164").fetchone()[0],"ENG1,GRD2,GN3,GN4,GN5,GN6,GN7,GN8,GN9,GN10,GN")
            self.assertEqual(conn.execute("SELECT arrival_day FROM schedule_supplemental_details WHERE train_no=55336 AND stop_sequence=12").fetchone()[0],2)
            self.assertEqual(conn.execute("SELECT arrival_day,departure_day FROM schedule_supplemental_details WHERE train_no=55346 AND stop_sequence=54").fetchone(),(2,2))
            self.assertEqual(conn.execute("SELECT arrival_day FROM schedule_supplemental_details WHERE train_no=55346 AND stop_sequence=55").fetchone()[0],2)
            self.assertIsNone(conn.execute("SELECT zone FROM train_supplemental_metadata WHERE train_no=55369").fetchone()[0])
            self.assertEqual(conn.execute("SELECT composition FROM coach_layouts WHERE train_no=54826").fetchone()[0],"ENG1,GRD2,GN3,GN4,GN5,GN6,GN7,GN8,GN9,GN10,GRD")
            self.assertEqual(conn.execute("SELECT COUNT(*) FROM schedules WHERE train_no=55362").fetchone()[0],13)
            self.assertEqual(conn.execute("SELECT composition FROM coach_layouts WHERE train_no=55362").fetchone()[0],
                             "ENG1,GRD2,GN3,GN4,GN5,GN6,GN7,GN8,GN9,GN10,GRD")
            for number in train_ids:
                count,min_seq,max_seq,distinct=conn.execute(
                    "SELECT COUNT(*),MIN(stop_seq),MAX(stop_seq),COUNT(DISTINCT stop_seq) FROM schedules WHERE train_no=?",
                    (number,)
                ).fetchone()
                self.assertEqual((min_seq,max_seq,distinct),(1,count,count),f"Stop number gap in {number}")
            self.assertEqual(conn.execute("SELECT COUNT(*) FROM schedule_supplemental_details WHERE source_patch_id=?",(PATCH_ID,)).fetchone()[0],3813)
            self.assertEqual(conn.execute("PRAGMA quick_check").fetchone()[0],"ok")
            conn.close()

            second=apply_patch(staged,DEFAULT_PATCH)
            self.assertEqual(second["after"],result["after"])

    def test_final_750_number_audit(self):
        fixture=json.loads(AUDIT_FIXTURE.read_text(encoding="utf-8"))
        numbers=fixture["train_numbers"]
        self.assertEqual((fixture["input_entry_count"],fixture["count"],len(numbers),len(set(numbers))),(751,750,750,750))
        with tempfile.TemporaryDirectory(prefix="etrain-audit-") as temp:
            staged=Path(temp)/"timetable.db"
            shutil.copy2(DATABASE,staged)
            apply_patch(staged,DEFAULT_PATCH)
            audit=audit_train_numbers(staged,numbers)
            self.assertEqual(audit["counts"],{
                "PRESENT_WITH_STOPS":750,"PRESENT_SUPPLEMENTAL_ONLY":0,
                "PRESENT_VIA_ALIAS":0,"PRESENT_EMPTY":0,"MISSING":0,
            })
            self.assertEqual(set(audit["categories"]["MISSING"]),set(load_and_validate_patch(DEFAULT_PATCH)["missing_train_numbers"]))

if __name__=="__main__":
    unittest.main(verbosity=2)
