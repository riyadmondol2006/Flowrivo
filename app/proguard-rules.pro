# BeanShell and the script bridge look members up by name.
-keep class bsh.** { *; }
-dontwarn bsh.**
-dontwarn javax.script.**
-dontwarn java.awt.**
-dontwarn javax.swing.**
-dontwarn org.apache.bsf.**
-keepclassmembers class * { @android.webkit.JavascriptInterface <methods>; }
-keep class com.riyadm.flowrivo.shell.** { *; }
-keep class com.riyadm.flowrivo.system.Tile* { *; }
-keep class rikka.shizuku.** { *; }
-dontwarn org.slf4j.**
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-keepattributes *Annotation*, InnerClasses, Signature
# Export as app: apksig reads its ASN.1 classes through annotations and field reflection.
-keep class com.android.apksig.internal.asn1.** { *; }
-keep @com.android.apksig.internal.asn1.Asn1Class class * { *; }
