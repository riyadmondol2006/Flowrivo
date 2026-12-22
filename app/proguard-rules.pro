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
