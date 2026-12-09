# Keep Shizuku UserService entry point, AIDL contracts, Services, and Tiles
-keep class com.flymeclose.s24.shizuku.FreeformUserService { *; }
-keep class com.flymeclose.s24.aidl.** { *; }
-keep class com.flymeclose.s24.service.FreeformGuardService { *; }
-keep class com.flymeclose.s24.tile.FreeformTileService { *; }
-keepclassmembers class * implements android.os.Parcelable {
    public static final android.os.Parcelable$Creator CREATOR;
}

# Keep Shizuku & HiddenApiBypass reflection entry points
-keep class rikka.shizuku.** { *; }
-keep class moe.shizuku.** { *; }
-keep class org.lsposed.hiddenapibypass.** { *; }
-dontwarn rikka.shizuku.**
-dontwarn moe.shizuku.**
-dontwarn org.lsposed.hiddenapibypass.**
