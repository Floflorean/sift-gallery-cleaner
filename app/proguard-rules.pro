# Keep readable stack traces and Media3 exception names for crash triage
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-keepnames class androidx.media3.** extends java.lang.Throwable

# Strip verbose/debug/info logs from release bytecode (keep w/e)
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
