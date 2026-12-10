# Keep line numbers for readable crash stack traces.
-keepattributes SourceFile,LineNumberTable,*Annotation*,Signature,InnerClasses,EnclosingMethod

# Persisted enum names (ControlCmd, etc.).
-keep enum net.neet.zoom.core.model.** { *; }

# Retrofit dynamic proxy interface.
-keep interface net.neet.zoom.core.network.api.IovApi { *; }

# Compile-only annotations referenced by Tink (androidx.security:security-crypto).
-dontwarn com.google.errorprone.annotations.CanIgnoreReturnValue
-dontwarn com.google.errorprone.annotations.CheckReturnValue
-dontwarn com.google.errorprone.annotations.Immutable
-dontwarn com.google.errorprone.annotations.RestrictedApi

# Eclipse Paho MQTT v3 loads logger / resource bundles reflectively.
-keep class org.eclipse.paho.client.mqttv3.** { *; }
-dontwarn org.eclipse.paho.client.mqttv3.**
