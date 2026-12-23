# Saved Nav3 keys are also resolved by their class name after restore.
-keepnames class ** implements androidx.navigation3.runtime.NavKey
-keepclassmembers class ** implements androidx.navigation3.runtime.NavKey { public static ** INSTANCE; }
