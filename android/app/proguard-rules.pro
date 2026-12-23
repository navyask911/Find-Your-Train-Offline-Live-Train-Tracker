# Room entities & DAOs
-keep class com.findyourtrain.app.data.** { *; }
-keep class * extends androidx.room.RoomDatabase { *; }

# Keep TelephonyCallback subclasses
-keep class com.findyourtrain.app.core.tracking.TelephonyTrackerService$* { *; }
