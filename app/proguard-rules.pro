# Keep JNI bridge classes/methods for zxing-cpp
-keep class zxingcpp.** { *; }
-keep interface zxingcpp.** { *; }

# Keep TileService entry point declared in AndroidManifest.xml
-keep class site.code4j.liteqr.entry.ScannerTileService { *; }
