# FreePodcast R8 Full Mode / ProGuard Rules

# ---------------------------------------------------------------------------
# 1. Optimization & Shrinkage Directives
# ---------------------------------------------------------------------------
-repackageclasses 'fp'
-allowaccessmodification

# Strip verbose/debug/info logging in release builds while retaining Log.w and Log.e
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int d(...);
    public static int i(...);
}

# ---------------------------------------------------------------------------
# 2. Attributes & Generic Signatures (Retrofit, Coroutines, Serialization)
# ---------------------------------------------------------------------------
-keepattributes Signature, InnerClasses, EnclosingMethod, RuntimeVisibleAnnotations, RuntimeVisibleParameterAnnotations, Exceptions, AnnotationDefault

# ---------------------------------------------------------------------------
# 3. kotlinx.serialization (R8 Full Mode safe)
# ---------------------------------------------------------------------------
-keep @interface kotlinx.serialization.Serializable
-keep @interface kotlinx.serialization.SerialName

# Keep Companion field & serializer() method names for reflective lookup
# (e.g., retrofit2.converter.kotlinx.serialization), while allowing obfuscation
# and repackaging of the @Serializable data classes themselves.
-keep,allowobfuscation @kotlinx.serialization.Serializable class com.freepodcast.**
-if @kotlinx.serialization.Serializable class com.freepodcast.**
-keepclasseswithmembers,allowobfuscation class <1> {
    static <1>$Companion Companion;
}

-if @kotlinx.serialization.Serializable class com.freepodcast.**
-keepclasseswithmembers,allowobfuscation class <1>$Companion {
    kotlinx.serialization.KSerializer serializer(...);
}

-if @kotlinx.serialization.Serializable class com.freepodcast.**
-keep,allowobfuscation,includedescriptorclasses class <1>$$serializer {
    *;
}

# ---------------------------------------------------------------------------
# 4. Retrofit + Coroutines
# ---------------------------------------------------------------------------
-keep interface com.freepodcast.data.remote.directory.*ApiService {
    <methods>;
}
-keep class kotlin.coroutines.Continuation

# ---------------------------------------------------------------------------
# 5. Room Database, Entities & DAO POJO Projections
# ---------------------------------------------------------------------------
# RoomDatabase subclass and KSP-generated *_Impl must retain exact class names
# because Room.getGeneratedImplementation() loads <Database>_Impl via Class.forName().
-keep class com.freepodcast.data.local.db.FreePodcastDatabase
-keep class com.freepodcast.data.local.db.FreePodcastDatabase_Impl {
    <init>();
}

-keep,allowobfuscation @androidx.room.Entity class com.freepodcast.** {
    <init>(...);
    <fields>;
}

-keepclasseswithmembers,allowobfuscation class com.freepodcast.data.local.db.dao.** {
    @androidx.room.ColumnInfo <fields>;
    <init>(...);
    <fields>;
}

-keepclasseswithmembers,allowobfuscation class com.freepodcast.data.local.db.dao.** {
    @androidx.room.Embedded <fields>;
    <init>(...);
    <fields>;
}

# ---------------------------------------------------------------------------
# 6. WorkManager Workers (instantiated reflectively by WorkerFactory)
# ---------------------------------------------------------------------------
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# ---------------------------------------------------------------------------
# 7. Media3 / Widget Entrypoints (complementing AAPT2 manifest rules)
# ---------------------------------------------------------------------------
-keep class com.freepodcast.widget.FreePodcastWidgetProvider {
    public <init>();
}
-keep class com.freepodcast.playback.FreePodcastMediaService {
    public <init>();
}

# ---------------------------------------------------------------------------
# 8. Targeted -dontwarn for Compile-Only Annotations & Optional TLS Providers
# ---------------------------------------------------------------------------
-dontwarn javax.annotation.**
-dontwarn org.codehaus.mojo.animal_sniffer.**
-dontwarn kotlin.annotations.jvm.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
