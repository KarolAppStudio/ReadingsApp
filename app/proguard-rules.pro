# Strip Logcat debug and verbose logging in release builds
-assumenosideeffects class android.util.Log {
    public static *** d(...);
    public static *** v(...);
    public static *** i(...);
}

# Keep Room entities and database classes
-keep class * extends androidx.room.RoomDatabase
-dontwarn androidx.room.paging.**

# Keep models and entities
-keepclassmembers class * {
    @androidx.room.Entity *;
    @androidx.room.Dao *;
}
