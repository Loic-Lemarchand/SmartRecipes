# Règles R8 (build release réduit, demandé le 2026-11-07 : téléchargement plus léger).
# Hilt, Room, WorkManager, Compose, Tink et kotlinx.coroutines fournissent leurs propres règles.

# kotlinx.serialization : sérialiseurs générés des classes @Serializable (DTO Supabase, données
# de la Data Layer, archive de recettes, réponses des fonctions Edge).
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod
-dontnote kotlinx.serialization.**
-keepclassmembers @kotlinx.serialization.Serializable class ** {
    *** Companion;
    *** INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.smartrecipes.**$$serializer { *; }
-keepclassmembers class com.smartrecipes.** {
    *** Companion;
}
-keep @kotlinx.serialization.Serializable class com.smartrecipes.** { *; }

# supabase-kt (sérialisation de ses propres types, plugins chargés par nom).
-keep class io.github.jan.supabase.** { *; }
-keep @kotlinx.serialization.Serializable class io.github.jan.supabase.** { *; }

# Ktor / OkHttp : classes optionnelles absentes sur Android.
-dontwarn org.slf4j.**
-dontwarn java.lang.management.**
-dontwarn io.ktor.util.debug.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Tink (protobuf allégé) : messages lus par réflexion.
-keep class * extends com.google.crypto.tink.shaded.protobuf.GeneratedMessageLite { *; }
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**

# Traces lisibles pour les rapports de plantage.
-keepattributes SourceFile, LineNumberTable
-renamesourcefileattribute SourceFile
