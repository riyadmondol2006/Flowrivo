# BeanShell and the script bridge look members up by name.
-keep class bsh.** { *; }
-dontwarn bsh.**
-dontwarn javax.script.**
-dontwarn java.awt.**
-dontwarn javax.swing.**
-dontwarn org.apache.bsf.**
-keepclassmembers class * { @android.webkit.JavascriptInterface <methods>; }
# The "vars" object handed to Java code. Nothing in the app calls its methods, so they'd be stripped.
-keepclassmembers class com.riyadm.flowrivo.actions.CodeActions$** { public <methods>; }
-keep class com.riyadm.flowrivo.shell.** { *; }
-keep class com.riyadm.flowrivo.system.Tile* { *; }
-keep class rikka.shizuku.** { *; }
-dontwarn org.slf4j.**
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-keepattributes *Annotation*, InnerClasses, Signature

# Created by name at run time. Newer shrinkers no longer keep constructors unless told to.
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-keep class * extends androidx.work.ListenableWorker { <init>(android.content.Context, androidx.work.WorkerParameters); }
-keep class * implements androidx.startup.Initializer { <init>(); }
-keep class * implements androidx.glance.appwidget.action.ActionCallback { <init>(); }
-keep class * extends androidx.glance.appwidget.GlanceAppWidget { <init>(); }
# The objects that Java and JavaScript steps talk to are called by method name.
-keep class com.riyadm.flowrivo.actions.CodeActions** { public <methods>; }
# Export as app: apksig reads its ASN.1 classes through annotations and field reflection.
-keep class com.android.apksig.internal.asn1.** { *; }
-keep @com.android.apksig.internal.asn1.Asn1Class class * { *; }
-keep class com.riyadm.flowrivo.actions.JavaTools { public <methods>; }
-keep class com.riyadm.flowrivo.actions.JavaShellResult { public <methods>; }
