import {
  CellTower,
  CoachLayout,
  PlatformData,
  SavedPnr,
  ScheduleStop,
  Station,
  Train,
} from '../types/rail';

export const DAY_MS = 86_400_000;
const NOW = Date.now();

export const CARRIER_BY_MNC: Record<number, string> = {
  857: 'Jio 4G',
  45: 'Airtel',
  86: 'Vi',
  71: 'BSNL',
};

export const STATIONS: Station[] = [
  // Bengaluru / Karnataka / South
  { id: 1, code: 'SBC', name: 'KSR Bengaluru City Jn', lat: 12.9781, lon: 77.5695, city: 'Bengaluru' },
  { id: 2, code: 'BNC', name: 'Bengaluru Cantt', lat: 12.9936, lon: 77.5979, city: 'Bengaluru' },
  { id: 3, code: 'KJM', name: 'Krishnarajapuram', lat: 13.0007, lon: 77.6766, city: 'Bengaluru' },
  { id: 4, code: 'BWT', name: 'Bangarapet Jn', lat: 12.9901, lon: 78.1818, city: 'Kolar' },
  { id: 5, code: 'JTJ', name: 'Jolarpettai Jn', lat: 12.5666, lon: 78.5735, city: 'Tirupattur' },
  { id: 6, code: 'MAS', name: 'MGR Chennai Central', lat: 13.0827, lon: 80.2755, city: 'Chennai' },
  { id: 7, code: 'MYA', name: 'Mandya', lat: 12.5218, lon: 76.8951, city: 'Mandya' },
  { id: 8, code: 'MYS', name: 'Mysuru Jn', lat: 12.3168, lon: 76.6448, city: 'Mysuru' },
  { id: 9, code: 'YPR', name: 'Yesvantpur Jn', lat: 13.0238, lon: 77.5504, city: 'Bengaluru' },
  { id: 10, code: 'TK', name: 'Tumakuru', lat: 13.3409, lon: 77.101, city: 'Tumakuru' },
  { id: 11, code: 'ASK', name: 'Arsikere Jn', lat: 13.3142, lon: 76.2564, city: 'Hassan' },
  { id: 12, code: 'DVG', name: 'Davanagere', lat: 14.4644, lon: 75.9218, city: 'Davanagere' },
  { id: 13, code: 'UBL', name: 'SSS Hubballi Jn', lat: 15.3497, lon: 75.1436, city: 'Hubballi' },
  { id: 14, code: 'DWR', name: 'Dharwad', lat: 15.4589, lon: 75.0078, city: 'Dharwad' },
  { id: 15, code: 'DMM', name: 'Dharmavaram Jn', lat: 14.4136, lon: 77.7219, city: 'Anantapur' },
  { id: 16, code: 'GTL', name: 'Guntakal Jn', lat: 15.1667, lon: 77.3667, city: 'Anantapur' },
  { id: 17, code: 'WADI', name: 'Wadi Jn', lat: 17.0537, lon: 76.9937, city: 'Kalaburagi' },
  { id: 18, code: 'PUNE', name: 'Pune Jn', lat: 18.5289, lon: 73.8744, city: 'Pune' },
  { id: 19, code: 'SC', name: 'Secunderabad Jn', lat: 17.4344, lon: 78.5013, city: 'Hyderabad' },
  { id: 20, code: 'BPL', name: 'Bhopal Jn', lat: 23.2683, lon: 77.4126, city: 'Bhopal' },
  { id: 21, code: 'NDLS', name: 'New Delhi', lat: 28.6429, lon: 77.2195, city: 'Delhi' },
  { id: 22, code: 'KPN', name: 'Kuppam', lat: 12.7478, lon: 78.3484, city: 'Chittoor' },
  { id: 23, code: 'KEN', name: 'Kengeri', lat: 12.9076, lon: 77.4848, city: 'Bengaluru' },
  { id: 24, code: 'CPT', name: 'Channapatna', lat: 12.6518, lon: 77.2089, city: 'Ramanagara' },
  { id: 25, code: 'RMGM', name: 'Ramanagaram', lat: 12.7209, lon: 77.2812, city: 'Ramanagara' },
  { id: 26, code: 'WFD', name: 'Whitefield', lat: 12.9964, lon: 77.7611, city: 'Bengaluru' },

  // Major National Metros & Corridors (Mumbai, Kolkata, Hyderabad, North, East, West)
  { id: 27, code: 'CSMT', name: 'Mumbai CSMT', lat: 18.9398, lon: 72.8355, city: 'Mumbai' },
  { id: 28, code: 'MMCT', name: 'Mumbai Central', lat: 18.969, lon: 72.8193, city: 'Mumbai' },
  { id: 29, code: 'TNA', name: 'Thane', lat: 19.186, lon: 72.9759, city: 'Mumbai' },
  { id: 30, code: 'KYN', name: 'Kalyan Jn', lat: 19.235, lon: 73.1305, city: 'Thane' },
  { id: 31, code: 'LNL', name: 'Lonavala', lat: 18.7481, lon: 73.4072, city: 'Pune' },
  { id: 32, code: 'ST', name: 'Surat', lat: 21.2049, lon: 72.8407, city: 'Surat' },
  { id: 33, code: 'BRC', name: 'Vadodara Jn', lat: 22.3106, lon: 73.1812, city: 'Vadodara' },
  { id: 34, code: 'ADI', name: 'Ahmedabad Jn', lat: 23.0268, lon: 72.6012, city: 'Ahmedabad' },
  { id: 35, code: 'KOTA', name: 'Kota Jn', lat: 25.2237, lon: 75.8797, city: 'Kota' },
  { id: 36, code: 'AGC', name: 'Agra Cantt', lat: 27.1578, lon: 77.9901, city: 'Agra' },
  { id: 37, code: 'CNB', name: 'Kanpur Central', lat: 26.4539, lon: 80.3511, city: 'Kanpur' },
  { id: 38, code: 'PRYJ', name: 'Prayagraj Jn', lat: 25.4472, lon: 81.8291, city: 'Prayagraj' },
  { id: 39, code: 'PNBE', name: 'Patna Jn', lat: 25.603, lon: 85.1376, city: 'Patna' },
  { id: 40, code: 'DDU', name: 'Pt DD Upadhyaya Jn', lat: 25.2799, lon: 83.1194, city: 'Mughalsarai' },
  { id: 41, code: 'DHN', name: 'Dhanbad Jn', lat: 23.7916, lon: 86.4275, city: 'Dhanbad' },
  { id: 42, code: 'HWH', name: 'Howrah Jn', lat: 22.5839, lon: 88.3426, city: 'Kolkata' },
  { id: 43, code: 'NGP', name: 'Nagpur Jn', lat: 21.1518, lon: 79.0882, city: 'Nagpur' },
  { id: 44, code: 'BZA', name: 'Vijayawada Jn', lat: 16.5186, lon: 80.6199, city: 'Vijayawada' },
  { id: 45, code: 'VSKP', name: 'Visakhapatnam', lat: 17.7215, lon: 83.2896, city: 'Visakhapatnam' },
  { id: 46, code: 'BBS', name: 'Bhubaneswar', lat: 20.2669, lon: 85.8435, city: 'Bhubaneswar' },
  { id: 47, code: 'CBE', name: 'Coimbatore Jn', lat: 10.9969, lon: 76.9665, city: 'Coimbatore' },
  { id: 48, code: 'KPD', name: 'Katpadi Jn', lat: 12.9718, lon: 79.1378, city: 'Vellore' },
  { id: 49, code: 'SA', name: 'Salem Jn', lat: 11.6695, lon: 78.1118, city: 'Salem' },
  { id: 50, code: 'TBM', name: 'Tambaram', lat: 12.9249, lon: 80.1275, city: 'Chennai' },
  { id: 51, code: 'MS', name: 'Chennai Egmore', lat: 13.0785, lon: 80.2614, city: 'Chennai' },
  { id: 52, code: 'MDU', name: 'Madurai Jn', lat: 9.9195, lon: 78.1107, city: 'Madurai' },
  { id: 53, code: 'HYB', name: 'Hyderabad Deccan', lat: 17.3924, lon: 78.4673, city: 'Hyderabad' },
  { id: 54, code: 'BSB', name: 'Varanasi Jn', lat: 25.3266, lon: 82.9863, city: 'Varanasi' },
];

export const STATION_BY_ID: Record<number, Station> = Object.fromEntries(
  STATIONS.map((s) => [s.id, s])
);

export const STATION_BY_CODE: Record<string, Station> = Object.fromEntries(
  STATIONS.map((s) => [s.code, s])
);

// Bitmask: Mon=1, Tue=2, Wed=4, Thu=8, Fri=16, Sat=32, Sun=64
const DAILY = 127;
const MON_TO_SAT = 63;
const EXCEPT_TUE = 125;
const EXCEPT_WED = 123;
const EXCEPT_THU = 119;

export const TRAINS: Train[] = [
  // South & Karnataka Hub
  { train_no: 12627, name: 'Karnataka Express', run_days: DAILY, type: 'SF' },
  { train_no: 16022, name: 'Kaveri Express', run_days: DAILY, type: 'EXP' },
  { train_no: 12609, name: 'Chennai – Mysuru SF Express', run_days: DAILY, type: 'SF' },
  { train_no: 12007, name: 'Chennai – Mysuru Shatabdi', run_days: EXCEPT_TUE, type: 'SHATABDI' },
  { train_no: 16216, name: 'Chamundi Express', run_days: DAILY, type: 'EXP' },
  { train_no: 16591, name: 'Hampi Express', run_days: DAILY, type: 'EXP' },
  { train_no: 20661, name: 'KSR Bengaluru – Dharwad Vande Bharat', run_days: EXCEPT_TUE, type: 'VB' },
  { train_no: 17325, name: 'Vishwamanava Express', run_days: DAILY, type: 'EXP' },
  { train_no: 6519, name: 'Bengaluru Cantt – Bangarapet MEMU', run_days: MON_TO_SAT, type: 'MEMU' },
  { train_no: 12785, name: 'Kacheguda – Mysuru SF Express', run_days: DAILY, type: 'SF' },
  { train_no: 20607, name: 'Chennai – Mysuru Vande Bharat', run_days: EXCEPT_WED, type: 'VB' },

  // Mumbai Corridors
  { train_no: 12123, name: 'Deccan Queen SF Express', run_days: DAILY, type: 'SF' },
  { train_no: 12951, name: 'Mumbai – New Delhi Tejas Rajdhani', run_days: DAILY, type: 'SF' },
  { train_no: 20901, name: 'Mumbai – Gandhinagar Vande Bharat', run_days: EXCEPT_WED, type: 'VB' },
  { train_no: 11013, name: 'Mumbai – Coimbatore Express', run_days: DAILY, type: 'EXP' },
  { train_no: 90105, name: 'CSMT – Kalyan Suburban Fast', run_days: DAILY, type: 'LOCAL' },

  // Delhi & Kolkata Corridors
  { train_no: 12302, name: 'New Delhi – Howrah Rajdhani', run_days: DAILY, type: 'SF' },
  { train_no: 22436, name: 'New Delhi – Varanasi Vande Bharat', run_days: EXCEPT_THU, type: 'VB' },
  { train_no: 12002, name: 'New Delhi – Bhopal Shatabdi', run_days: DAILY, type: 'SHATABDI' },
  { train_no: 12840, name: 'Howrah – Chennai Mail', run_days: DAILY, type: 'SF' },

  // Hyderabad, Chennai & East Coast Corridors
  { train_no: 12723, name: 'Telangana Express', run_days: DAILY, type: 'SF' },
  { train_no: 20834, name: 'Secunderabad – Visakhapatnam Vande Bharat', run_days: EXCEPT_TUE, type: 'VB' },
  { train_no: 12637, name: 'Pandian SF Express', run_days: DAILY, type: 'SF' },
  { train_no: 66011, name: 'Chennai – Katpadi MEMU', run_days: MON_TO_SAT, type: 'MEMU' },
];

export const SCHEDULES: ScheduleStop[] = [
  // 12627 Karnataka Express (SBC -> NDLS)
  { train_no: 12627, station_id: 1, stop_seq: 1, arrival_min: 1160, departure_min: 1160, distance_km: 0, platform_hint: '1' },
  { train_no: 12627, station_id: 2, stop_seq: 2, arrival_min: 1170, departure_min: 1172, distance_km: 4.5, platform_hint: '2' },
  { train_no: 12627, station_id: 9, stop_seq: 3, arrival_min: 1190, departure_min: 1195, distance_km: 12.1, platform_hint: '4' },
  { train_no: 12627, station_id: 15, stop_seq: 4, arrival_min: 1375, departure_min: 1380, distance_km: 178.4, platform_hint: '1' },
  { train_no: 12627, station_id: 16, stop_seq: 5, arrival_min: 1505, departure_min: 1510, distance_km: 279.0, platform_hint: '3' },
  { train_no: 12627, station_id: 17, stop_seq: 6, arrival_min: 1765, departure_min: 1770, distance_km: 508.6, platform_hint: '2' },
  { train_no: 12627, station_id: 18, stop_seq: 7, arrival_min: 2050, departure_min: 2060, distance_km: 794.0, platform_hint: '1' },
  { train_no: 12627, station_id: 20, stop_seq: 8, arrival_min: 2810, departure_min: 2820, distance_km: 1701.2, platform_hint: '2' },
  { train_no: 12627, station_id: 21, stop_seq: 9, arrival_min: 3420, departure_min: 3420, distance_km: 2406.5, platform_hint: '4' },

  // 16022 Kaveri Express (MYS -> MAS)
  { train_no: 16022, station_id: 8, stop_seq: 1, arrival_min: 1260, departure_min: 1260, distance_km: 0, platform_hint: '6' },
  { train_no: 16022, station_id: 7, stop_seq: 2, arrival_min: 1300, departure_min: 1302, distance_km: 45.2, platform_hint: '2' },
  { train_no: 16022, station_id: 24, stop_seq: 3, arrival_min: 1335, departure_min: 1336, distance_km: 83.4, platform_hint: '1' },
  { train_no: 16022, station_id: 25, stop_seq: 4, arrival_min: 1347, departure_min: 1348, distance_km: 94.6, platform_hint: '1' },
  { train_no: 16022, station_id: 23, stop_seq: 5, arrival_min: 1384, departure_min: 1385, distance_km: 126.1, platform_hint: '2' },
  { train_no: 16022, station_id: 1, stop_seq: 6, arrival_min: 1410, departure_min: 1430, distance_km: 138.8, platform_hint: '7' },
  { train_no: 16022, station_id: 2, stop_seq: 7, arrival_min: 1442, departure_min: 1444, distance_km: 143.3, platform_hint: '1' },
  { train_no: 16022, station_id: 3, stop_seq: 8, arrival_min: 1456, departure_min: 1458, distance_km: 152.8, platform_hint: '2' },
  { train_no: 16022, station_id: 26, stop_seq: 9, arrival_min: 1470, departure_min: 1471, distance_km: 162.4, platform_hint: '2' },
  { train_no: 16022, station_id: 4, stop_seq: 10, arrival_min: 1515, departure_min: 1517, distance_km: 209.1, platform_hint: '3' },
  { train_no: 16022, station_id: 22, stop_seq: 11, arrival_min: 1545, departure_min: 1546, distance_km: 243.5, platform_hint: '1' },
  { train_no: 16022, station_id: 5, stop_seq: 12, arrival_min: 1585, departure_min: 1590, distance_km: 286.0, platform_hint: '3' },
  { train_no: 16022, station_id: 48, stop_seq: 13, arrival_min: 1660, departure_min: 1662, distance_km: 370.1, platform_hint: '1' },
  { train_no: 16022, station_id: 6, stop_seq: 14, arrival_min: 1845, departure_min: 1845, distance_km: 499.6, platform_hint: '9' },

  // 12609 Chennai - Mysuru SF Express (MAS -> MYS)
  { train_no: 12609, station_id: 6, stop_seq: 1, arrival_min: 815, departure_min: 815, distance_km: 0, platform_hint: '8' },
  { train_no: 12609, station_id: 48, stop_seq: 2, arrival_min: 930, departure_min: 932, distance_km: 129.5, platform_hint: '2' },
  { train_no: 12609, station_id: 5, stop_seq: 3, arrival_min: 1020, departure_min: 1025, distance_km: 213.6, platform_hint: '2' },
  { train_no: 12609, station_id: 22, stop_seq: 4, arrival_min: 1060, departure_min: 1061, distance_km: 256.1, platform_hint: '2' },
  { train_no: 12609, station_id: 4, stop_seq: 5, arrival_min: 1094, departure_min: 1096, distance_km: 290.5, platform_hint: '1' },
  { train_no: 12609, station_id: 26, stop_seq: 6, arrival_min: 1138, departure_min: 1140, distance_km: 337.2, platform_hint: '1' },
  { train_no: 12609, station_id: 3, stop_seq: 7, arrival_min: 1152, departure_min: 1154, distance_km: 346.8, platform_hint: '1' },
  { train_no: 12609, station_id: 2, stop_seq: 8, arrival_min: 1168, departure_min: 1170, distance_km: 356.3, platform_hint: '2' },
  { train_no: 12609, station_id: 1, stop_seq: 9, arrival_min: 1200, departure_min: 1215, distance_km: 360.8, platform_hint: '5' },
  { train_no: 12609, station_id: 23, stop_seq: 10, arrival_min: 1235, departure_min: 1236, distance_km: 373.5, platform_hint: '1' },
  { train_no: 12609, station_id: 25, stop_seq: 11, arrival_min: 1268, departure_min: 1269, distance_km: 405.0, platform_hint: '2' },
  { train_no: 12609, station_id: 24, stop_seq: 12, arrival_min: 1280, departure_min: 1281, distance_km: 416.2, platform_hint: '2' },
  { train_no: 12609, station_id: 7, stop_seq: 13, arrival_min: 1320, departure_min: 1322, distance_km: 454.4, platform_hint: '1' },
  { train_no: 12609, station_id: 8, stop_seq: 14, arrival_min: 1380, departure_min: 1380, distance_km: 499.6, platform_hint: '4' },

  // 12007 Shatabdi Express (MAS -> MYS)
  { train_no: 12007, station_id: 6, stop_seq: 1, arrival_min: 360, departure_min: 360, distance_km: 0, platform_hint: '2' },
  { train_no: 12007, station_id: 48, stop_seq: 2, arrival_min: 458, departure_min: 460, distance_km: 129.5, platform_hint: '1' },
  { train_no: 12007, station_id: 5, stop_seq: 3, arrival_min: 525, departure_min: 527, distance_km: 213.6, platform_hint: '1' },
  { train_no: 12007, station_id: 4, stop_seq: 4, arrival_min: 590, departure_min: 591, distance_km: 290.5, platform_hint: '2' },
  { train_no: 12007, station_id: 3, stop_seq: 5, arrival_min: 632, departure_min: 633, distance_km: 346.8, platform_hint: '1' },
  { train_no: 12007, station_id: 1, stop_seq: 6, arrival_min: 660, departure_min: 665, distance_km: 360.8, platform_hint: '1' },
  { train_no: 12007, station_id: 8, stop_seq: 7, arrival_min: 785, departure_min: 785, distance_km: 499.6, platform_hint: '1' },

  // 20607 Chennai - Mysuru Vande Bharat (MAS -> MYS)
  { train_no: 20607, station_id: 6, stop_seq: 1, arrival_min: 350, departure_min: 350, distance_km: 0, platform_hint: '2' },
  { train_no: 20607, station_id: 48, stop_seq: 2, arrival_min: 443, departure_min: 445, distance_km: 129.5, platform_hint: '1' },
  { train_no: 20607, station_id: 1, stop_seq: 3, arrival_min: 620, departure_min: 625, distance_km: 360.8, platform_hint: '7' },
  { train_no: 20607, station_id: 8, stop_seq: 4, arrival_min: 740, departure_min: 740, distance_km: 499.6, platform_hint: '1' },

  // 16216 Chamundi Express (MYS -> SBC)
  { train_no: 16216, station_id: 8, stop_seq: 1, arrival_min: 405, departure_min: 405, distance_km: 0, platform_hint: '3' },
  { train_no: 16216, station_id: 7, stop_seq: 2, arrival_min: 444, departure_min: 445, distance_km: 45.2, platform_hint: '1' },
  { train_no: 16216, station_id: 24, stop_seq: 3, arrival_min: 480, departure_min: 481, distance_km: 83.4, platform_hint: '1' },
  { train_no: 16216, station_id: 25, stop_seq: 4, arrival_min: 492, departure_min: 493, distance_km: 94.6, platform_hint: '1' },
  { train_no: 16216, station_id: 23, stop_seq: 5, arrival_min: 530, departure_min: 531, distance_km: 126.1, platform_hint: '2' },
  { train_no: 16216, station_id: 1, stop_seq: 6, arrival_min: 565, departure_min: 565, distance_km: 138.8, platform_hint: '6' },

  // 16591 Hampi Express (UBL -> MYS)
  { train_no: 16591, station_id: 13, stop_seq: 1, arrival_min: 1100, departure_min: 1100, distance_km: 0, platform_hint: '1' },
  { train_no: 16591, station_id: 16, stop_seq: 2, arrival_min: 1450, departure_min: 1460, distance_km: 257.4, platform_hint: '4' },
  { train_no: 16591, station_id: 15, stop_seq: 3, arrival_min: 1570, departure_min: 1575, distance_km: 358.0, platform_hint: '2' },
  { train_no: 16591, station_id: 9, stop_seq: 4, arrival_min: 1765, departure_min: 1770, distance_km: 524.2, platform_hint: '3' },
  { train_no: 16591, station_id: 1, stop_seq: 5, arrival_min: 1800, departure_min: 1815, distance_km: 536.3, platform_hint: '8' },
  { train_no: 16591, station_id: 23, stop_seq: 6, arrival_min: 1835, departure_min: 1836, distance_km: 549.0, platform_hint: '1' },
  { train_no: 16591, station_id: 7, stop_seq: 7, arrival_min: 1905, departure_min: 1907, distance_km: 630.0, platform_hint: '2' },
  { train_no: 16591, station_id: 8, stop_seq: 8, arrival_min: 1965, departure_min: 1965, distance_km: 675.1, platform_hint: '5' },

  // 20661 Vande Bharat Express (SBC -> DWR)
  { train_no: 20661, station_id: 1, stop_seq: 1, arrival_min: 345, departure_min: 345, distance_km: 0, platform_hint: '7' },
  { train_no: 20661, station_id: 9, stop_seq: 2, arrival_min: 360, departure_min: 362, distance_km: 12.1, platform_hint: '1' },
  { train_no: 20661, station_id: 12, stop_seq: 3, arrival_min: 545, departure_min: 547, distance_km: 325.4, platform_hint: '2' },
  { train_no: 20661, station_id: 13, stop_seq: 4, arrival_min: 670, departure_min: 675, distance_km: 469.5, platform_hint: '1' },
  { train_no: 20661, station_id: 14, stop_seq: 5, arrival_min: 705, departure_min: 705, distance_km: 489.7, platform_hint: '2' },

  // 17325 Vishwamanava Express (UBL -> MYS via SBC)
  { train_no: 17325, station_id: 13, stop_seq: 1, arrival_min: 525, departure_min: 525, distance_km: 0, platform_hint: '2' },
  { train_no: 17325, station_id: 12, stop_seq: 2, arrival_min: 660, departure_min: 662, distance_km: 144.1, platform_hint: '1' },
  { train_no: 17325, station_id: 11, stop_seq: 3, arrival_min: 805, departure_min: 808, distance_km: 303.6, platform_hint: '2' },
  { train_no: 17325, station_id: 10, stop_seq: 4, arrival_min: 895, departure_min: 897, distance_km: 399.5, platform_hint: '1' },
  { train_no: 17325, station_id: 9, stop_seq: 5, arrival_min: 970, departure_min: 975, distance_km: 457.4, platform_hint: '2' },
  { train_no: 17325, station_id: 1, stop_seq: 6, arrival_min: 1005, departure_min: 1020, distance_km: 469.5, platform_hint: '3' },
  { train_no: 17325, station_id: 7, stop_seq: 7, arrival_min: 1125, departure_min: 1127, distance_km: 563.1, platform_hint: '2' },
  { train_no: 17325, station_id: 8, stop_seq: 8, arrival_min: 1185, departure_min: 1185, distance_km: 608.3, platform_hint: '2' },

  // 06519 BNC -> BWT MEMU (Bengaluru local corridor)
  { train_no: 6519, station_id: 2, stop_seq: 1, arrival_min: 485, departure_min: 485, distance_km: 0, platform_hint: '3' },
  { train_no: 6519, station_id: 3, stop_seq: 2, arrival_min: 500, departure_min: 501, distance_km: 9.5, platform_hint: '3' },
  { train_no: 6519, station_id: 26, stop_seq: 3, arrival_min: 515, departure_min: 516, distance_km: 19.1, platform_hint: '2' },
  { train_no: 6519, station_id: 4, stop_seq: 4, arrival_min: 575, departure_min: 575, distance_km: 65.8, platform_hint: '4' },

  // 12785 Kacheguda - Mysuru SF Express
  { train_no: 12785, station_id: 19, stop_seq: 1, arrival_min: 1145, departure_min: 1145, distance_km: 0, platform_hint: '5' },
  { train_no: 12785, station_id: 15, stop_seq: 2, arrival_min: 1620, departure_min: 1625, distance_km: 482.5, platform_hint: '3' },
  { train_no: 12785, station_id: 9, stop_seq: 3, arrival_min: 1815, departure_min: 1820, distance_km: 648.7, platform_hint: '2' },
  { train_no: 12785, station_id: 2, stop_seq: 4, arrival_min: 1835, departure_min: 1837, distance_km: 656.3, platform_hint: '1' },
  { train_no: 12785, station_id: 1, stop_seq: 5, arrival_min: 1855, departure_min: 1865, distance_km: 660.8, platform_hint: '2' },
  { train_no: 12785, station_id: 23, stop_seq: 6, arrival_min: 1882, departure_min: 1883, distance_km: 673.5, platform_hint: '1' },
  { train_no: 12785, station_id: 7, stop_seq: 7, arrival_min: 1945, departure_min: 1947, distance_km: 754.5, platform_hint: '1' },
  { train_no: 12785, station_id: 8, stop_seq: 8, arrival_min: 2010, departure_min: 2010, distance_km: 799.7, platform_hint: '1' },

  // 12123 Deccan Queen SF Express (CSMT -> PUNE)
  { train_no: 12123, station_id: 27, stop_seq: 1, arrival_min: 1030, departure_min: 1030, distance_km: 0, platform_hint: '9' },
  { train_no: 12123, station_id: 30, stop_seq: 2, arrival_min: 1085, departure_min: 1087, distance_km: 53.3, platform_hint: '4' },
  { train_no: 12123, station_id: 31, stop_seq: 3, arrival_min: 1170, departure_min: 1172, distance_km: 127.8, platform_hint: '2' },
  { train_no: 12123, station_id: 18, stop_seq: 4, arrival_min: 1225, departure_min: 1225, distance_km: 191.7, platform_hint: '1' },

  // 12951 Mumbai - New Delhi Tejas Rajdhani (MMCT -> NDLS)
  { train_no: 12951, station_id: 28, stop_seq: 1, arrival_min: 1020, departure_min: 1020, distance_km: 0, platform_hint: '1' },
  { train_no: 12951, station_id: 32, stop_seq: 2, arrival_min: 1188, departure_min: 1193, distance_km: 263.1, platform_hint: '1' },
  { train_no: 12951, station_id: 33, stop_seq: 3, arrival_min: 1280, departure_min: 1290, distance_km: 392.8, platform_hint: '2' },
  { train_no: 12951, station_id: 35, stop_seq: 4, arrival_min: 1640, departure_min: 1650, distance_km: 919.6, platform_hint: '1' },
  { train_no: 12951, station_id: 21, stop_seq: 5, arrival_min: 1952, departure_min: 1952, distance_km: 1384.4, platform_hint: '3' },

  // 20901 Mumbai - Gandhinagar/Ahmedabad Vande Bharat (MMCT -> ADI)
  { train_no: 20901, station_id: 28, stop_seq: 1, arrival_min: 360, departure_min: 360, distance_km: 0, platform_hint: '2' },
  { train_no: 20901, station_id: 32, stop_seq: 2, arrival_min: 502, departure_min: 505, distance_km: 263.1, platform_hint: '1' },
  { train_no: 20901, station_id: 33, stop_seq: 3, arrival_min: 587, departure_min: 590, distance_km: 392.8, platform_hint: '1' },
  { train_no: 20901, station_id: 34, stop_seq: 4, arrival_min: 675, departure_min: 675, distance_km: 493.0, platform_hint: '1' },

  // 11013 Mumbai - Coimbatore Express (CSMT -> PUNE -> SBC -> CBE)
  { train_no: 11013, station_id: 27, stop_seq: 1, arrival_min: 1355, departure_min: 1355, distance_km: 0, platform_hint: '15' },
  { train_no: 11013, station_id: 29, stop_seq: 2, arrival_min: 1385, departure_min: 1387, distance_km: 33.4, platform_hint: '5' },
  { train_no: 11013, station_id: 30, stop_seq: 3, arrival_min: 1410, departure_min: 1413, distance_km: 53.3, platform_hint: '5' },
  { train_no: 11013, station_id: 18, stop_seq: 4, arrival_min: 1580, departure_min: 1585, distance_km: 191.7, platform_hint: '2' },
  { train_no: 11013, station_id: 17, stop_seq: 5, arrival_min: 1945, departure_min: 1950, distance_km: 604.2, platform_hint: '1' },
  { train_no: 11013, station_id: 16, stop_seq: 6, arrival_min: 2210, departure_min: 2220, distance_km: 833.8, platform_hint: '2' },
  { train_no: 11013, station_id: 15, stop_seq: 7, arrival_min: 2340, departure_min: 2345, distance_km: 934.4, platform_hint: '1' },
  { train_no: 11013, station_id: 1, stop_seq: 8, arrival_min: 2635, departure_min: 2650, distance_km: 1112.8, platform_hint: '4' },
  { train_no: 11013, station_id: 49, stop_seq: 9, arrival_min: 2880, departure_min: 2885, distance_km: 1338.1, platform_hint: '3' },
  { train_no: 11013, station_id: 47, stop_seq: 10, arrival_min: 3055, departure_min: 3055, distance_km: 1502.4, platform_hint: '2' },

  // 90105 CSMT - Kalyan Suburban Fast Local
  { train_no: 90105, station_id: 27, stop_seq: 1, arrival_min: 510, departure_min: 510, distance_km: 0, platform_hint: '4' },
  { train_no: 90105, station_id: 29, stop_seq: 2, arrival_min: 544, departure_min: 545, distance_km: 33.4, platform_hint: '6' },
  { train_no: 90105, station_id: 30, stop_seq: 3, arrival_min: 568, departure_min: 568, distance_km: 53.3, platform_hint: '3' },

  // 12302 New Delhi - Howrah Rajdhani (NDLS -> HWH)
  { train_no: 12302, station_id: 21, stop_seq: 1, arrival_min: 1010, departure_min: 1010, distance_km: 0, platform_hint: '12' },
  { train_no: 12302, station_id: 37, stop_seq: 2, arrival_min: 1297, departure_min: 1302, distance_km: 440.5, platform_hint: '1' },
  { train_no: 12302, station_id: 38, stop_seq: 3, arrival_min: 1418, departure_min: 1420, distance_km: 635.2, platform_hint: '1' },
  { train_no: 12302, station_id: 40, stop_seq: 4, arrival_min: 1518, departure_min: 1528, distance_km: 787.6, platform_hint: '2' },
  { train_no: 12302, station_id: 41, stop_seq: 5, arrival_min: 1795, departure_min: 1800, distance_km: 1190.0, platform_hint: '2' },
  { train_no: 12302, station_id: 42, stop_seq: 6, arrival_min: 2035, departure_min: 2035, distance_km: 1451.4, platform_hint: '9' },

  // 22436 New Delhi - Varanasi Vande Bharat (NDLS -> BSB)
  { train_no: 22436, station_id: 21, stop_seq: 1, arrival_min: 360, departure_min: 360, distance_km: 0, platform_hint: '16' },
  { train_no: 22436, station_id: 37, stop_seq: 2, arrival_min: 608, departure_min: 610, distance_km: 440.5, platform_hint: '1' },
  { train_no: 22436, station_id: 38, stop_seq: 3, arrival_min: 728, departure_min: 730, distance_km: 635.2, platform_hint: '1' },
  { train_no: 22436, station_id: 54, stop_seq: 4, arrival_min: 840, departure_min: 840, distance_km: 758.9, platform_hint: '4' },

  // 12002 New Delhi - Bhopal Shatabdi (NDLS -> BPL)
  { train_no: 12002, station_id: 21, stop_seq: 1, arrival_min: 360, departure_min: 360, distance_km: 0, platform_hint: '1' },
  { train_no: 12002, station_id: 36, stop_seq: 2, arrival_min: 477, departure_min: 482, distance_km: 194.6, platform_hint: '1' },
  { train_no: 12002, station_id: 20, stop_seq: 3, arrival_min: 865, departure_min: 865, distance_km: 701.8, platform_hint: '1' },

  // 12840 Howrah - Chennai Mail (HWH -> BBS -> VSKP -> BZA -> MAS)
  { train_no: 12840, station_id: 42, stop_seq: 1, arrival_min: 1430, departure_min: 1430, distance_km: 0, platform_hint: '21' },
  { train_no: 12840, station_id: 46, stop_seq: 2, arrival_min: 1815, departure_min: 1820, distance_km: 437.3, platform_hint: '1' },
  { train_no: 12840, station_id: 45, stop_seq: 3, arrival_min: 2225, departure_min: 2245, distance_km: 881.2, platform_hint: '1' },
  { train_no: 12840, station_id: 44, stop_seq: 4, arrival_min: 2620, departure_min: 2630, distance_km: 1230.6, platform_hint: '6' },
  { train_no: 12840, station_id: 6, stop_seq: 5, arrival_min: 3060, departure_min: 3060, distance_km: 1662.1, platform_hint: '5' },

  // 12723 Telangana Express (HYB -> SC -> NGP -> BPL -> NDLS)
  { train_no: 12723, station_id: 53, stop_seq: 1, arrival_min: 360, departure_min: 360, distance_km: 0, platform_hint: '1' },
  { train_no: 12723, station_id: 19, stop_seq: 2, arrival_min: 382, departure_min: 385, distance_km: 9.8, platform_hint: '1' },
  { train_no: 12723, station_id: 43, stop_seq: 3, arrival_min: 920, departure_min: 925, distance_km: 583.4, platform_hint: '2' },
  { train_no: 12723, station_id: 20, stop_seq: 4, arrival_min: 1245, departure_min: 1255, distance_km: 974.9, platform_hint: '2' },
  { train_no: 12723, station_id: 36, stop_seq: 5, arrival_min: 1630, departure_min: 1632, distance_km: 1482.1, platform_hint: '2' },
  { train_no: 12723, station_id: 21, stop_seq: 6, arrival_min: 1840, departure_min: 1840, distance_km: 1676.7, platform_hint: '5' },

  // 20834 Secunderabad - Visakhapatnam Vande Bharat (SC -> BZA -> VSKP)
  { train_no: 20834, station_id: 19, stop_seq: 1, arrival_min: 900, departure_min: 900, distance_km: 0, platform_hint: '1' },
  { train_no: 20834, station_id: 44, stop_seq: 2, arrival_min: 1140, departure_min: 1145, distance_km: 350.5, platform_hint: '1' },
  { train_no: 20834, station_id: 45, stop_seq: 3, arrival_min: 1410, departure_min: 1410, distance_km: 699.9, platform_hint: '1' },

  // 12637 Pandian SF Express (MS -> TBM -> MDU)
  { train_no: 12637, station_id: 51, stop_seq: 1, arrival_min: 1280, departure_min: 1280, distance_km: 0, platform_hint: '1' },
  { train_no: 12637, station_id: 50, stop_seq: 2, arrival_min: 1308, departure_min: 1310, distance_km: 24.8, platform_hint: '5' },
  { train_no: 12637, station_id: 52, stop_seq: 3, arrival_min: 1765, departure_min: 1765, distance_km: 493.4, platform_hint: '1' },

  // 66011 Chennai - Katpadi MEMU (MAS -> KPD)
  { train_no: 66011, station_id: 6, stop_seq: 1, arrival_min: 460, departure_min: 460, distance_km: 0, platform_hint: '12' },
  { train_no: 66011, station_id: 48, stop_seq: 2, arrival_min: 615, departure_min: 615, distance_km: 129.5, platform_hint: '3' },
];

export const COACH_LAYOUTS: CoachLayout[] = [
  { train_no: 12627, composition: 'ENG,SLR,GEN,GEN,S1,S2,S3,S4,S5,PC,B1,B2,B3,B4,A1,A2,HA1,SLR' },
  { train_no: 16022, composition: 'ENG,EOG,GEN,GEN,S1,S2,S3,S4,S5,S6,B1,B2,B3,A1,A2,GEN,SLR' },
  { train_no: 12609, composition: 'ENG,SLR,GEN,D1,D2,D3,D4,C1,C2,GEN,GEN,SLR' },
  { train_no: 12007, composition: 'ENG,EOG,EC1,EC2,C1,C2,C3,C4,C5,C6,C7,C8,EOG' },
  { train_no: 20607, composition: 'ENG,C1,C2,C3,EC1,C4,C5,C6,C7,TR' },
  { train_no: 16216, composition: 'ENG,SLR,GEN,GEN,D1,D2,D3,D4,C1,GEN,GEN,SLR' },
  { train_no: 16591, composition: 'ENG,SLR,GEN,S1,S2,S3,S4,S5,S6,B1,B2,B3,A1,A2,GEN,SLR' },
  { train_no: 20661, composition: 'ENG,C1,C2,C3,EC1,C4,C5,C6,C7,TR' },
  { train_no: 17325, composition: 'ENG,SLR,GEN,GEN,D1,D2,D3,D4,D5,D6,C1,GEN,SLR' },
  { train_no: 6519, composition: 'ENG,MEMU-1,MEMU-2,MEMU-3,MEMU-4,MEMU-5,MEMU-6,TR' },
  { train_no: 12785, composition: 'ENG,EOG,GEN,S1,S2,S3,S4,S5,B1,B2,B3,A1,A2,GEN,EOG' },
  { train_no: 12123, composition: 'ENG,SLR,D1,D2,D3,D4,D5,D6,C1,C2,C3,C4,PC,D7,D8,SLR' },
  { train_no: 12951, composition: 'ENG,EOG,B1,B2,B3,B4,B5,B6,B7,B8,PC,A1,A2,A3,A4,H1,EOG' },
  { train_no: 20901, composition: 'ENG,C1,C2,C3,C4,C5,C6,EC1,EC2,C7,C8,C9,C10,C11,C12,TR' },
  { train_no: 11013, composition: 'ENG,SLR,GEN,S1,S2,S3,S4,S5,S6,S7,B1,B2,B3,A1,A2,GEN,SLR' },
  { train_no: 90105, composition: 'ENG,EMU-1,EMU-2,EMU-3,EMU-4,FC-1,EMU-5,EMU-6,FC-2,EMU-7,EMU-8,TR' },
  { train_no: 12302, composition: 'ENG,EOG,B1,B2,B3,B4,B5,B6,B7,B8,PC,A1,A2,A3,A4,H1,EOG' },
  { train_no: 22436, composition: 'ENG,C1,C2,C3,C4,C5,C6,EC1,EC2,C7,C8,C9,C10,C11,C12,TR' },
  { train_no: 12002, composition: 'ENG,EOG,EC1,EC2,C1,C2,C3,C4,C5,C6,C7,C8,C9,C10,EOG' },
  { train_no: 12840, composition: 'ENG,SLR,GEN,S1,S2,S3,S4,S5,S6,S7,B1,B2,B3,B4,A1,A2,GEN,SLR' },
  { train_no: 12723, composition: 'ENG,EOG,GEN,S1,S2,S3,S4,S5,S6,PC,B1,B2,B3,B4,A1,A2,H1,EOG' },
  { train_no: 20834, composition: 'ENG,C1,C2,C3,C4,C5,C6,EC1,C7,C8,C9,TR' },
  { train_no: 12637, composition: 'ENG,EOG,GEN,S1,S2,S3,S4,S5,S6,B1,B2,B3,A1,A2,H1,GEN,EOG' },
  { train_no: 66011, composition: 'ENG,MEMU-1,MEMU-2,MEMU-3,MEMU-4,MEMU-5,MEMU-6,TR' },
];

export const INITIAL_PLATFORM_DATA: PlatformData[] = [
  { train_no: 12609, station_code: 'SBC', platform_no: '5', source: 'USER_CONFIRMED', confidence_count: 6, last_verified_at: NOW - 2 * DAY_MS },
  { train_no: 12609, station_code: 'MYS', platform_no: '4', source: 'OSM', confidence_count: 2, last_verified_at: NOW - 14 * DAY_MS },
  { train_no: 12609, station_code: 'KJM', platform_no: '1', source: 'USER_CONFIRMED', confidence_count: 4, last_verified_at: NOW - 1 * DAY_MS },
  { train_no: 12609, station_code: 'BWT', platform_no: '1', source: 'ESTIMATED', confidence_count: 1, last_verified_at: NOW - 20 * DAY_MS },
  { train_no: 12627, station_code: 'SBC', platform_no: '1', source: 'USER_CONFIRMED', confidence_count: 9, last_verified_at: NOW - 1 * DAY_MS },
  { train_no: 12627, station_code: 'YPR', platform_no: '4', source: 'USER_CONFIRMED', confidence_count: 5, last_verified_at: NOW - 3 * DAY_MS },
  { train_no: 12627, station_code: 'PUNE', platform_no: '1', source: 'OSM', confidence_count: 2, last_verified_at: NOW - 12 * DAY_MS },
  { train_no: 12627, station_code: 'NDLS', platform_no: '4', source: 'USER_CONFIRMED', confidence_count: 11, last_verified_at: NOW - 1 * DAY_MS },
  { train_no: 16022, station_code: 'MYS', platform_no: '6', source: 'USER_CONFIRMED', confidence_count: 5, last_verified_at: NOW - 2 * DAY_MS },
  { train_no: 16022, station_code: 'SBC', platform_no: '7', source: 'USER_CONFIRMED', confidence_count: 8, last_verified_at: NOW - 1 * DAY_MS },
  { train_no: 16216, station_code: 'MYS', platform_no: '3', source: 'OSM', confidence_count: 2, last_verified_at: NOW - 15 * DAY_MS },
  { train_no: 16216, station_code: 'SBC', platform_no: '6', source: 'USER_CONFIRMED', confidence_count: 4, last_verified_at: NOW - 3 * DAY_MS },
  { train_no: 12007, station_code: 'SBC', platform_no: '1', source: 'USER_CONFIRMED', confidence_count: 12, last_verified_at: NOW - 1 * DAY_MS },
  { train_no: 20661, station_code: 'SBC', platform_no: '7', source: 'USER_CONFIRMED', confidence_count: 7, last_verified_at: NOW - 2 * DAY_MS },
  { train_no: 6519, station_code: 'BNC', platform_no: '3', source: 'USER_CONFIRMED', confidence_count: 4, last_verified_at: NOW - 2 * DAY_MS },
  { train_no: 12123, station_code: 'CSMT', platform_no: '9', source: 'USER_CONFIRMED', confidence_count: 14, last_verified_at: NOW - 1 * DAY_MS },
  { train_no: 12123, station_code: 'PUNE', platform_no: '1', source: 'USER_CONFIRMED', confidence_count: 10, last_verified_at: NOW - 2 * DAY_MS },
  { train_no: 12951, station_code: 'MMCT', platform_no: '1', source: 'USER_CONFIRMED', confidence_count: 18, last_verified_at: NOW - 1 * DAY_MS },
  { train_no: 12951, station_code: 'NDLS', platform_no: '3', source: 'USER_CONFIRMED', confidence_count: 13, last_verified_at: NOW - 2 * DAY_MS },
  { train_no: 12302, station_code: 'NDLS', platform_no: '12', source: 'USER_CONFIRMED', confidence_count: 15, last_verified_at: NOW - 1 * DAY_MS },
  { train_no: 12302, station_code: 'HWH', platform_no: '9', source: 'USER_CONFIRMED', confidence_count: 17, last_verified_at: NOW - 1 * DAY_MS },
  { train_no: 22436, station_code: 'NDLS', platform_no: '16', source: 'USER_CONFIRMED', confidence_count: 11, last_verified_at: NOW - 1 * DAY_MS },
  { train_no: 12840, station_code: 'HWH', platform_no: '21', source: 'OSM', confidence_count: 3, last_verified_at: NOW - 9 * DAY_MS },
  { train_no: 12723, station_code: 'SC', platform_no: '1', source: 'USER_CONFIRMED', confidence_count: 8, last_verified_at: NOW - 2 * DAY_MS },
  { train_no: 20834, station_code: 'SC', platform_no: '1', source: 'USER_CONFIRMED', confidence_count: 9, last_verified_at: NOW - 1 * DAY_MS },
  { train_no: 12637, station_code: 'MS', platform_no: '1', source: 'USER_CONFIRMED', confidence_count: 10, last_verified_at: NOW - 2 * DAY_MS },
  { train_no: 90105, station_code: 'CSMT', platform_no: '4', source: 'USER_CONFIRMED', confidence_count: 7, last_verified_at: NOW - 1 * DAY_MS },
];

// Deterministic realistic tower fingerprints generated along EVERY train's route segments
export function getTowersForTrain(trainNo: number): CellTower[] {
  const stops = SCHEDULES.filter((s) => s.train_no === trainNo).sort((a, b) => a.stop_seq - b.stop_seq);
  const towers: CellTower[] = [];
  const mncs = [857, 45, 86, 71];
  let seed = trainNo * 100;

  for (let i = 0; i < stops.length - 1; i++) {
    const start = stops[i];
    const end = stops[i + 1];
    const segLen = Math.max(1, end.distance_km - start.distance_km);
    const towerCount = Math.max(2, Math.min(6, Math.round(segLen / 22) + 2));

    for (let t = 0; t < towerCount; t++) {
      seed += 17;
      const offsetKm = Number(((segLen * t) / towerCount).toFixed(1));
      const mnc = mncs[(i + t) % mncs.length];
      towers.push({
        cid: 20000 + ((seed * 31) % 45000),
        lac: 4040 + ((trainNo + i) % 180),
        mnc,
        route_segment_id: trainNo * 100 + start.stop_seq,
        offset_km: offsetKm,
        carrier: CARRIER_BY_MNC[mnc],
      });
    }
  }
  return towers;
}

export const TOTAL_SEEDED_TOWERS = TRAINS.reduce(
  (sum, train) => sum + getTowersForTrain(train.train_no).length,
  0
);

export const INITIAL_SAVED_PNRS: SavedPnr[] = [
  {
    pnr_number: '4128956320',
    label: 'Mysuru Weekend',
    train_no: 12609,
    journey_date: NOW + 18 * 3_600_000,
    from_station: 'SBC',
    to_station: 'MYS',
    last_status: 'CNF / C1 / 42 (Window)',
    last_checked_at: NOW - 3 * 3_600_000,
    is_pinned: true,
  },
  {
    pnr_number: '6349012875',
    label: 'Home Trip (Delhi)',
    train_no: 12627,
    journey_date: NOW + 5 * DAY_MS,
    from_station: 'SBC',
    to_station: 'NDLS',
    last_status: 'RAC 14 / B3',
    last_checked_at: NOW - 12 * 3_600_000,
    is_pinned: false,
  },
  {
    pnr_number: '2874109563',
    label: 'Chennai Office Visit',
    train_no: 16022,
    journey_date: NOW - 4 * DAY_MS,
    from_station: 'SBC',
    to_station: 'MAS',
    last_status: 'CNF / A1 / 18 (Completed)',
    last_checked_at: NOW - 5 * DAY_MS,
    is_pinned: false,
  },
];

export const ROADMAP_PHASES = [
  {
    id: 1,
    title: 'Phase 1 — Foundation & Offline Timetable',
    summary: 'Create GitHub repo (releases + pages), prepare timetable.db (stations + FTS5 + schedules), build app shell and offline search.',
  },
  {
    id: 2,
    title: 'Phase 2 — PNR Manager & Autofill',
    summary: 'Build user_data.db, Saved PNR Manager, 48h auto-archiving, and sandboxed WebView with one-tap autofill.',
  },
  {
    id: 3,
    title: 'Phase 3 — Cell Tower Pipeline & Auto-Updater',
    summary: 'Run Python spatial filter on OpenCelliD + OSM to produce towers.db.gz; wire DatabaseUpdater with manifest.json.',
  },
  {
    id: 4,
    title: 'Phase 4 — Offline Live Tracking & Alarms',
    summary: 'Build TelephonyTrackerService, rolling 5-cell sequence matching, dead-reckoning fallback, and Destination Alarm.',
  },
  {
    id: 5,
    title: 'Phase 5 — Crowdsourcing & Platform Verification',
    summary: 'Connect Supabase Free for opt-in pings, manual Arrived/Departed reporting, and 1-tap platform picker.',
  },
  {
    id: 6,
    title: 'Phase 6 — Real-World Field Testing',
    summary: 'Field test on Bengaluru local and express train routes to verify Cell ID handovers and tune signal filtering.',
  },
  {
    id: 7,
    title: 'Phase 7 — Monetization, Compliance & Launch',
    summary: 'Integrate AdMob + annual pass, complete Data Safety & background location demo, add OpenCelliD attribution, launch.',
  },
];

export const BLUEPRINT_MANIFEST_JSON = `{
  "timetable_version": 202613,
  "timetable_url": "https://github.com/<username>/<repo>/releases/download/v2026.13/timetable.db.gz",
  "towers_version": 202613,
  "towers_url": "https://github.com/<username>/<repo>/releases/download/v2026.13/towers.db.gz"
}`;

export const BLUEPRINT_SCHEMA_SQL = `-- timetable.db (Read-Only, Bundled + Delta Updated)
CREATE TABLE stations (
  id INTEGER PRIMARY KEY,
  code TEXT UNIQUE NOT NULL,
  name TEXT NOT NULL,
  lat REAL NOT NULL,
  lon REAL NOT NULL
);

CREATE VIRTUAL TABLE stations_fts
  USING fts5(code, name, content='stations', content_rowid='id');

CREATE TABLE trains (
  train_no INTEGER PRIMARY KEY,
  name TEXT NOT NULL,
  run_days INTEGER NOT NULL,
  type TEXT
);

CREATE TABLE schedules (
  train_no INTEGER NOT NULL,
  station_id INTEGER NOT NULL,
  stop_seq INTEGER NOT NULL,
  arrival_min INTEGER NOT NULL,
  departure_min INTEGER NOT NULL,
  distance_km REAL NOT NULL,
  platform_hint TEXT,
  PRIMARY KEY (train_no, stop_seq)
);

CREATE TABLE coach_layouts (
  train_no INTEGER PRIMARY KEY,
  composition TEXT NOT NULL
);

CREATE TABLE platform_data (
  train_no INTEGER NOT NULL,
  station_code TEXT NOT NULL,
  platform_no TEXT NOT NULL,
  source TEXT NOT NULL,
  confidence_count INTEGER DEFAULT 1,
  last_verified_at INTEGER,
  PRIMARY KEY (train_no, station_code)
);

-- towers.db (Read-Only, Bundled + Delta Updated)
CREATE TABLE cell_towers (
  cid INTEGER NOT NULL,
  lac INTEGER NOT NULL,
  mnc INTEGER NOT NULL,
  route_segment_id INTEGER NOT NULL,
  offset_km REAL NOT NULL,
  PRIMARY KEY (cid, lac, mnc)
);
CREATE INDEX idx_segment ON cell_towers(route_segment_id);

-- user_data.db (Local Read/Write, Never Overwritten)
CREATE TABLE saved_pnrs (
  pnr_number TEXT PRIMARY KEY,
  label TEXT,
  train_no INTEGER,
  journey_date INTEGER,
  from_station TEXT,
  to_station TEXT,
  last_status TEXT,
  last_checked_at INTEGER,
  is_pinned INTEGER DEFAULT 0
);

CREATE TABLE recent_searches (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  query_type TEXT NOT NULL,
  query_value TEXT NOT NULL,
  searched_at INTEGER NOT NULL
);`;

export const BLUEPRINT_PIPELINE_PY = `# Run locally on your PC using scripts/build_databases.py:
#
# 1. Build bundled seed DBs from scripts/seed_indian_railways.json:
#    python3 scripts/build_databases.py --mode seed --out-dir dist_db --version 202612
#
# 2. Build full real-world India DBs (OpenCelliD + HDX HOT OSM + Railways JSON/CSV):
#    python3 scripts/build_databases.py --mode real \\
#      --opencellid data/404.csv.gz data/405.csv.gz \\
#      --schedules data/schedules.json \\
#      --stations data/stations.json \\
#      --hdx-railways data/hotosm_ind_railways_lines_geojson.zip data/hotosm_ind_railways_points_geojson.zip \\
#      --max-dist-km 2.5 \\
#      --repo-url https://github.com/<user>/<repo> \\
#      --version 202613 \\
#      --out-dir dist_db
`;

export const PERMISSIONS_COMPLIANCE = [
  {
    permission: 'INTERNET',
    purpose: 'Delta DB updates, PNR portal WebView, opt-in live status',
    action: 'Standard manifest permission',
  },
  {
    permission: 'ACCESS_COARSE / FINE_LOCATION',
    purpose: 'Required by Android to read CellInfo / Cell IDs offline',
    action: 'Prominent in-app disclosure before prompt',
  },
  {
    permission: 'ACCESS_BACKGROUND_LOCATION',
    purpose: 'Destination alarm & uninterrupted in-train tracking',
    action: 'Play Console review demo video required',
  },
  {
    permission: 'FOREGROUND_SERVICE_LOCATION',
    purpose: 'Keep active trip tracker service alive',
    action: 'Persistent ongoing notification',
  },
  {
    permission: 'POST_NOTIFICATIONS',
    purpose: 'Destination alarms & 3h pre-departure PNR reminders',
    action: 'Runtime prompt on Android 13+',
  },
];
