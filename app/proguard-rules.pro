# No reflection-based models are used. Org.json is part of Android.
-keep class com.yasin.assistant.service.** { *; }

# Compile-time annotations used by Tink (inside androidx.security:security-crypto).
# They are not part of the APK, so R8 can ignore them.
-dontwarn com.google.errorprone.annotations.CanIgnoreReturnValue
-dontwarn com.google.errorprone.annotations.CheckReturnValue
-dontwarn com.google.errorprone.annotations.Immutable
-dontwarn com.google.errorprone.annotations.RestrictedApi
-dontwarn javax.annotation.Nullable
-dontwarn javax.annotation.concurrent.GuardedBy

# 1.19.7: keep line numbers and signatures for readable crash reports.
-keepattributes SourceFile,LineNumberTable,Signature,InnerClasses,EnclosingMethod

# 1.19.7: Room entities, DAOs and database classes (reflection / generated code).
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-dontwarn androidx.room.paging.**
