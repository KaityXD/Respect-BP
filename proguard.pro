
-dontshrink
-dontoptimize
-allowaccessmodification

-repackageclasses 'kat.respect.b2.o'
-flattenpackagehierarchy 'kat.respect.b2.o'
-useuniqueclassmembernames
-dontusemixedcaseclassnames
-renamesourcefileattribute SourceFile

-overloadaggressively

-keepattributes Exceptions,InnerClasses,Signature,Deprecated,EnclosingMethod
-keepattributes *Annotation*,AnnotationDefault

-keep public class kat.respect.b2.RespectB2Mod { *; }

-keep class kat.respect.b2.mixin.** { *; }

-keep class kat.respect.b2.bridge.** { *; }
-keep class kat.respect.b2.event.** { *; }
-keep class kat.respect.b2.friend.** { *; }
-keep class kat.respect.b2.gui.** { *; }
-keep class kat.respect.b2.module.** { *; }
-keep class kat.respect.b2.nanovg.** { *; }
-keep class kat.respect.b2.render.** { *; }
-keep class kat.respect.b2.rotation.** { *; }
-keep class kat.respect.b2.util.** { *; }

-keep public class kat.respect.b2.auth.AuthTerminal {
    public static void main(java.lang.String[]);
}

-dontwarn kotlin.**

-dontwarn java.lang.invoke.MethodHandle
