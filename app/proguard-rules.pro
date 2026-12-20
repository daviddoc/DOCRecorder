# DOCRecorder R8 / ProGuard Rules
-keepattributes SourceFile,LineNumberTable
-keepattributes Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations

# Keep native JNI entrypoints & AI runtimes (sherpa-onnx & llama.cpp)
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}
-keep class com.k2fsa.sherpa.onnx.** { *; }
-dontwarn com.k2fsa.sherpa.onnx.**
-keep class net.ladenthin.llama.** { *; }
-dontwarn net.ladenthin.llama.**
-keep class de.kherud.llama.** { *; }
-dontwarn de.kherud.llama.**
-keep class io.github.ljcamargo.llamacpp.** { *; }
-dontwarn io.github.ljcamargo.llamacpp.**
-keep class dev.ffmpegkit.** { *; }
-dontwarn dev.ffmpegkit.**
-keep class com.example.ai.** { *; }

# Room Database
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-dontwarn androidx.room.paging.**

# Moshi JSON
-keep class com.squareup.moshi.** { *; }
-keep @com.squareup.moshi.JsonClass class * { *; }
-keepclassmembers class * {
    @com.squareup.moshi.FromJson <methods>;
    @com.squareup.moshi.ToJson <methods>;
}
-keep class com.example.updater.** { *; }

# OkHttp & Retrofit
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}

# Coroutines
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}
