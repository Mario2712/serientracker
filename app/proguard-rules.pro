# Release build (R8). Room, WorkManager, Compose, Retrofit and kotlinx.serialization ship their own consumer rules;
# the rules below keep our own serializable classes (TMDB responses, backup) safe as well.

# kotlinx.serialization: generated serializers and Companion.serializer() of our classes.
-keepattributes *Annotation*, InnerClasses, Signature, Exceptions
-dontnote kotlinx.serialization.**
-keepclassmembers @kotlinx.serialization.Serializable class io.github.mario2712.serientracker.** {
    *** Companion;
    *** INSTANCE;
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class io.github.mario2712.serientracker.**$$serializer { *; }
-keep @kotlinx.serialization.Serializable class io.github.mario2712.serientracker.** { *; }

# Retrofit service interfaces (suspend functions need their generic signatures).
-keep,allowobfuscation interface io.github.mario2712.serientracker.data.remote.** { *; }
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation

# Enums are stored by name in the database, the backup and the settings.
-keepclassmembers enum io.github.mario2712.serientracker.** { *; }
