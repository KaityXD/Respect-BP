# ==============================================================================
# Respect b2 — ProGuard obfuscation config
#
# Strategy:
#  - rename + repackage EVERYTHING except the module-API surface (remote
#    module jars are compiled against those names) and the Fabric/mixin
#    entry points
#  - no shrinking (ProGuard can't see the remote modules' references) and no
#    optimization (keep bytecode behavior 100% identical)
#  - strip all debug info (line numbers, local variable tables, param names)
#  - nested jars under META-INF/jars (kotlin runtime, gson, lwjgl-nanovg) and
#    resources (assets, fabric.mod.json, mixins json) pass through untouched
# ==============================================================================

-dontshrink
-dontoptimize
-allowaccessmodification

-repackageclasses 'kat.respect.b2.o'
-flattenpackagehierarchy 'kat.respect.b2.o'
-useuniqueclassmembernames
-dontusemixedcaseclassnames
-overloadaggressively
-renamesourcefileattribute SourceFile

-keepattributes Exceptions,InnerClasses,Signature,Deprecated,EnclosingMethod
-keepattributes Annotation,AnnotationDefault,*Annotation*
-keepattributes RuntimeVisibleAnnotations,RuntimeInvisibleAnnotations
-keepattributes RuntimeVisibleParameterAnnotations,RuntimeInvisibleParameterAnnotations

# --- Fabric entrypoint (fabric.mod.json) ------------------------------------
-keep public class kat.respect.b2.RespectB2Mod { *; }

# --- Auth terminal entry point (spawned by name via `java -cp jar ...`) -----
-keep class kat.respect.b2.auth.AuthTerminal {
    public static void main(java.lang.String[]);
}

# --- Mixins + accessors (respectb2.mixins.json; accessors are module API) ----
-keep class kat.respect.b2.mixin.** { *; }

# --- Module API surface: remote module jars reference these by name ---------
# Class names must survive (module jars are compiled against them), but only
# the public/protected surface — private internals get renamed like
# everything else.
-keep class kat.respect.b2.bridge.** { public protected *; }
-keep class kat.respect.b2.event.** { public protected *; }
-keep class kat.respect.b2.friend.** { public protected *; }
-keep class kat.respect.b2.gui.** { public protected *; }
-keep class kat.respect.b2.module.** { public protected *; }
-keep class kat.respect.b2.nanovg.** { public protected *; }
-keep class kat.respect.b2.render.** { public protected *; }
-keep class kat.respect.b2.rotation.** { public protected *; }
-keep class kat.respect.b2.util.** { public protected *; }

# noise from nested-jar libs that aren't on the library classpath
-dontwarn kotlin.**

# MethodHandle.invoke is polymorphic — ProGuard can't verify it against the JDK
-dontwarn java.lang.invoke.MethodHandle