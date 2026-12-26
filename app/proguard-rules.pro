# Keep data model classes and telephony reflection helpers if release minification is enabled
-keep class com.bandwatch.signal.model.** { *; }

# Shizuku starts this class by name
-keep class com.bandwatch.signal.shizuku.** { *; }
