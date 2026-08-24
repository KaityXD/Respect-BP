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
-renamesourcefileattribute SourceFile

-keepattributes Exceptions,InnerClasses,Signature,Deprecated,EnclosingMethod
-keepattributes Annotation,AnnotationDefault,*Annotation*
-keepattributes RuntimeVisibleAnnotations,RuntimeInvisibleAnnotations
-keepattributes RuntimeVisibleParameterAnnotations,RuntimeInvisibleParameterAnnotations

# --- Fabric entrypoint (fabric.mod.json) ------------------------------------
-keep public class kat.respect.b2.RespectB2Mod { *; }

# --- Mixins + accessors (respectb2.mixins.json; accessors are module API) ----
-keep class kat.respect.b2.mixin.** { *; }

# --- Module API surface: remote module jars reference these by name ---------
-keep class kat.respect.b2.bridge.** { *; }
-keep class kat.respect.b2.event.** { *; }
-keep class kat.respect.b2.friend.** { *; }
-keep class kat.respect.b2.gui.** { *; }
-keep class kat.respect.b2.module.** { *; }
-keep class kat.respect.b2.nanovg.** { *; }
-keep class kat.respect.b2.render.** { *; }
-keep class kat.respect.b2.rotation.** { *; }
-keep class kat.respect.b2.util.** { *; }

# --- Auth & Loader subsystems (AuthTerminal standalone CLI & runtime loader) -
-keep class kat.respect.b2.auth.** { *; }
-keep class kat.respect.b2.loader.** { *; }

# noise from nested-jar libs that aren't on the library classpath
-dontwarn kotlin.**

# MethodHandle.invoke is polymorphic — ProGuard can't verify it against the JDK
-dontwarn java.lang.invoke.MethodHandle