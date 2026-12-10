# The optional Shizuku lock calls Shizuku.newProcess by reflection.
-keep class rikka.shizuku.Shizuku { *; }
# Strip android.util.Log calls from release builds, so nothing is ever logged.
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
    public static int w(...);
    public static int e(...);
}
