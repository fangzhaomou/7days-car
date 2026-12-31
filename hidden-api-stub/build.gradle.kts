plugins {
    id("java-library")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    // 使用本地 Android SDK 提供的 android.jar（仅编译期依赖 android.graphics.Rect / ActivityManager / SurfaceControl 等）
    val sdkDirProp = rootProject.file("local.properties").takeIf { it.isFile }?.readLines()
        ?.firstOrNull { it.startsWith("sdk.dir=") }
        ?.substringAfter("sdk.dir=")
        ?.replace("\\:", ":")
        ?.replace("\\\\", "\\")
        ?: System.getenv("ANDROID_HOME")
        ?: System.getenv("ANDROID_SDK_ROOT")
        ?: error("Cannot locate Android SDK for :hidden-api-stub")
    val androidJar = file("$sdkDirProp/platforms/android-35/android.jar")
    compileOnly(files(androidJar))
}
