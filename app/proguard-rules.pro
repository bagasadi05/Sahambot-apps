# SahamBot ProGuard / R8 Production Release Rules
# Hardened for R8 full mode (isMinifyEnabled = true, isShrinkResources = true)

# ==============================================================================
# 1. Diagnostics, Annotations, Generics & Kotlin Metadata
# ==============================================================================
-keepattributes SourceFile,LineNumberTable
-keepattributes Signature,InnerClasses,EnclosingMethod,Exceptions
-keepattributes RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations,RuntimeVisibleTypeAnnotations
-keepattributes *Annotation*

-keep class kotlin.Metadata { *; }
-keep class kotlin.jvm.internal.DefaultConstructorMarker

# ==============================================================================
# 2. Room v6 (SahamBotDatabase, Entities, DAOs, Migrations & Generated _Impl)
# ==============================================================================
-keep class com.example.data.local.SahamBotDatabase { *; }
-keep class com.example.data.local.SahamBotDatabase_Impl { *; }
-keep class com.example.data.local.**_Impl { *; }
-keep class * extends androidx.room.RoomDatabase { *; }
-keep class * extends androidx.room.migration.Migration { *; }
-keep @androidx.room.Database class * { *; }
-keep @androidx.room.Entity class * { *; }
-keep @androidx.room.Dao interface * { *; }
-keep @androidx.room.Dao class * { *; }
-keepclassmembers class * {
    @androidx.room.* <methods>;
}

# ==============================================================================
# 3. Moshi (@JsonClass Codegen Adapters, SafeDoubleAdapter & All DTOs)
# ==============================================================================
-keep @com.squareup.moshi.JsonClass class * { *; }
-keep class **JsonAdapter {
    public <init>(com.squareup.moshi.Moshi);
    public <init>(com.squareup.moshi.Moshi, java.lang.reflect.Type[]);
}
-keepclassmembers class * {
    @com.squareup.moshi.FromJson <methods>;
    @com.squareup.moshi.ToJson <methods>;
    @com.squareup.moshi.Json <fields>;
    @com.squareup.moshi.Json <methods>;
}
-keep class com.example.data.remote.SafeDoubleAdapter { *; }
-keep class com.example.data.remote.** { *; }
-keep class com.example.data.backup.** { *; }
-keep class com.example.ai.** { *; }

# ==============================================================================
# 4. Domain Models & Enums (com.example.domain + persisted app enums)
# ==============================================================================
-keep class com.example.domain.** { *; }
-keep enum com.example.domain.** { *; }
-keep enum com.example.data.local.** { *; }
-keep enum com.example.data.remote.** { *; }
-keep enum com.example.data.cloud.** { *; }
-keep enum com.example.ai.** { *; }
-keepclassmembers enum com.example.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# ==============================================================================
# 5. WorkManager CoroutineWorker Subclasses
# ==============================================================================
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class * extends androidx.work.CoroutineWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class com.example.workers.ScheduledMarketAutomationWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
    *;
}
-keep class com.example.workers.PriceAlertBackgroundWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
    *;
}
-keep class com.example.workers.** { *; }

# ==============================================================================
# 6. Retrofit & OkHttp
# ==============================================================================
-keep,allowobfuscation,allowshrinking interface retrofit2.Call
-keep,allowobfuscation,allowshrinking class retrofit2.Response
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}
-if interface * { @retrofit2.http.* <methods>; }
-keep,allowobfuscation interface <1>
-keep interface com.example.data.remote.SahamBotApi { *; }
-keep interface com.example.data.remote.YahooFinanceService { *; }
-dontwarn retrofit2.**
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.codehaus.mojo.animal_sniffer.IgnoreJRERequirement
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn org.bouncycastle.**

# ==============================================================================
# 7. Firebase Auth, Firestore, AI Logic, App Check & Credential Manager
# ==============================================================================
-keep @androidx.annotation.Keep class * { *; }
-keepclassmembers class * {
    @androidx.annotation.Keep *;
}
-keep class com.example.data.cloud.** { *; }
-keepclassmembers class com.example.data.cloud.** {
    public <init>(...);
    *;
}
# Firebase Auth, Firestore, AI Logic, and App Check ship their own consumer R8 rules.
-keep class androidx.credentials.** { *; }
-keep class com.google.android.libraries.identity.googleid.** { *; }
-dontwarn com.google.firebase.ai.**
-dontwarn com.google.firebase.firestore.**
-dontwarn com.google.firebase.auth.**
-dontwarn com.google.firebase.appcheck.**
-dontwarn com.google.android.recaptcha.**

# ==============================================================================
# 8. Security, Diagnostics, Notifications & Home Screen Widget
# ==============================================================================
-keep class com.example.security.** { *; }
-keep class com.example.widget.** { *; }
-keep class com.example.notifications.** { *; }

# ==============================================================================
# 9. Kotlin Coroutines R8 Full Mode Safety
# ==============================================================================
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
