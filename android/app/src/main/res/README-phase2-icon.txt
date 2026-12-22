Find Your Train — Phase 2 Android icon asset bundle

Source artwork: branding/find-your-train-source.webp (1024x1024)
Generator: scripts/generate_android_icons.py (requires Pillow)

Background sample: #081830, sampled from source pixel (80,110) in the upper-left
interior navy corner. The outermost canvas corner is white matte outside the
source's rounded-square artwork; that matte is replaced with sampled navy for
full-bleed legacy and Play Store assets.

Adaptive foreground: excludes the baked-in “Find Train” label and fits the
train/orange arc/compass subject inside the central 66% safe zone.

Generated mipmap buckets:
  mdpi      legacy 48x48; adaptive 108x108
  hdpi      legacy 72x72; adaptive 162x162
  xhdpi     legacy 96x96; adaptive 216x216
  xxhdpi    legacy 144x144; adaptive 324x324
  xxxhdpi   legacy 192x192; adaptive 432x432

Generated notification icon buckets:
  drawable-mdpi/ic_stat_train.png       24x24
  drawable-hdpi/ic_stat_train.png        24x24
  drawable-xhdpi/ic_stat_train.png      32x32
  drawable-xxhdpi/ic_stat_train.png     48x48
  drawable-xxxhdpi/ic_stat_train.png    64x64

Adaptive XML:
  mipmap-anydpi-v26/ic_launcher.xml
  mipmap-anydpi-v26/ic_launcher_round.xml
Both reference @mipmap/ic_launcher_background and @mipmap/ic_launcher_foreground.

Play Store asset: android/app/src/main/play/ic_launcher-512.png (512x512,
opaque square full-bleed composition; no rounded-corner mask baked in).

Wiring patch: android-icon-wiring.patch
It adds application android:icon and android:roundIcon and switches both
TelephonyTrackerService notification builders to R.drawable.ic_stat_train.

Verification performed with Pillow/XML parsing: all expected resources exist;
no zero-byte files; foreground PNGs are RGBA with transparency; background PNGs
are solid opaque RGBA #081830; Play icon is opaque RGBA; adaptive XML references
resolve to generated mipmap file names. No Gradle build was run.
