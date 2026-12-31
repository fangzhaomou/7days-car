# Preserve stack trace line numbers for automotive runtime debugging
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Preserve JNI native classes and methods bound to libqqcar_saf.so
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}
-keep class com.qqmusic.car.spatial.SafNativeEngine { *; }
-keep class com.qqmusic.car.spatial.SafNativeEngine$Companion { *; }
-keep class com.qqmusic.car.spatial.EqNativeEngine { *; }
-keep class com.qqmusic.car.spatial.EqNativeEngine$Companion { *; }
-keep class com.qqmusic.car.spatial.NativeVorbisDecoder { *; }
-keep class com.qqmusic.car.spatial.NativeVorbisDecoder$Companion { *; }
-keep class com.qqmusic.car.data.ApkPatcher { *; }

# Preserve AndroidViewModel constructor invoked by ViewModelProvider
-keep class com.qqmusic.car.ui.CarMusicViewModel {
    public <init>(android.app.Application);
}

# Preserve app enum names/lookups persisted in SharedPreferences & JSON configs
-keepclassmembers enum com.qqmusic.car.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Preserve Flyme Auto 原车地图跨进程 Parcelable 契约、Android 11 ActivityView 与 Root 虚拟屏进程入口
-keep class com.ecarx.navi.** { *; }
-keepclassmembers class * implements android.os.Parcelable {
    public static final ** CREATOR;
}
-keep class com.qqmusic.car.navi.** { *; }
-keep class com.qqmusic.car.navi.RootDisplayHostMain {
    public static void main(java.lang.String[]);
}
-keep class com.qqmusic.car.navi.CarTaskSplitHostMain {
    public static void main(java.lang.String[]);
}
-keep class com.qqmusic.car.navi.RootMapBinderProvider { *; }
-dontwarn android.window.**
-keep class com.qqmusic.car.launcher.CarLauncherActivity { *; }
-keep class com.qqmusic.car.launcher.CarLauncherPreviewActivity { *; }

# Preserve 内嵌无线 CarPlay MFi 3.0 JNI 与 UID 1000 app_process 反射入口
-keep class com.qqmusic.car.carplay.mfi.MfiCoprocessor { *; }
-keep class com.qqmusic.car.carplay.wifi.SoftApHelperMain { *; }
-keep class com.qqmusic.car.carplay.wifi.SoftApHelperMain$* { *; }
-keep class com.qqmusic.car.carplay.navi.LynkHudBridgeHostMain { *; }
-keep class com.qqmusic.car.carplay.navi.LynkHudBridgeHostMain$* { *; }
-dontwarn android.net.IIntResultListener**
-dontwarn org.bouncycastle.**

# Release 态剔除冗余低级调试日志（保留 Log.w / Log.e 故障定位日志），减少字符串拼接与 logd IPC 开销
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
