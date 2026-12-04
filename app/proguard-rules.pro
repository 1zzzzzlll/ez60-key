# Keep line numbers for readable crash stack traces.
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod

# Persisted and intent-serialized enum names (AlertRule, ThemeMode, ControlCmd, etc.).
-keep enum net.neet.zoom.core.model.** { *; }

# Retrofit dynamic proxy interface.
-keep interface net.neet.zoom.core.network.api.IovApi { *; }

# WorkManager workers instantiated reflectively by class name.
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# CLI helper invoked via app_process (scripts/copy_session.sh).
-keep class net.neet.zoom.SessionPort {
    public static void main(java.lang.String[]);
}

# Compile-only annotations referenced by Tink (androidx.security:security-crypto).
-dontwarn com.google.errorprone.annotations.CanIgnoreReturnValue
-dontwarn com.google.errorprone.annotations.CheckReturnValue
-dontwarn com.google.errorprone.annotations.Immutable
-dontwarn com.google.errorprone.annotations.RestrictedApi

# Eclipse Paho MQTT v3 loads logger / resource bundles reflectively.
-keep class org.eclipse.paho.client.mqttv3.** { *; }
-dontwarn org.eclipse.paho.client.mqttv3.**
