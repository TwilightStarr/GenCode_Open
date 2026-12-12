# Release derlemesinde R8 (küçültme + karartma) açıktır. Yeni bir kütüphane eklenince release APK'yı sına.

# ---- JVM'e özgü, Android'de olmayan sınıflar (Ktor / SLF4J / OkHttp isteğe bağlı bağımlılıkları) ----
-dontwarn java.lang.management.**
-dontwarn javax.management.**
-dontwarn java.beans.**
-dontwarn javax.naming.**
-dontwarn sun.misc.Signal
-dontwarn sun.misc.SignalHandler
-dontwarn reactor.blockhound.**
-dontwarn org.slf4j.**
-dontwarn io.ktor.**
-dontwarn com.typesafe.config.**

# OkHttp isteğe bağlı sağlayıcılar
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**

# ---- Ktor (sunucu CIO + istemci) ----
# Ktor bazı iç yapılarını yansıma / atomicfu alan güncelleyicileri ile kullanır; karartılmadan tutulur.
-keep class io.ktor.** { *; }
-keepclassmembers class io.ktor.** { volatile <fields>; }

# ---- kotlinx.serialization ----
# Kütüphane kendi kurallarını getirir; aşağıdakiler ek güvencedir.
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod
-dontnote kotlinx.serialization.**
-keepclassmembers class **$$serializer { *; }
-keepclasseswithmembers class * {
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclassmembers @kotlinx.serialization.Serializable class com.gencode.app.** {
    *** Companion;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.gencode.app.**$$serializer { *; }

# ---- Hata ayıklama: yığın izlerinde satır numaraları kalsın, kaynak dosya adı gizlensin ----
-keepattributes SourceFile, LineNumberTable
-renamesourcefileattribute SourceFile
