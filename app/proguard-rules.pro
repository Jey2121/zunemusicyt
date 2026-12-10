# Add project specific ProGuard rules here.
# Keep NewPipeExtractor / Rhino JS engine classes used for YouTube stream extraction
-keep class org.mozilla.javascript.** { *; }
-keep class org.mozilla.classfile.ClassFileWriter
-dontwarn org.mozilla.javascript.tools.**
-dontwarn org.jsoup.**

# Keep InnerTubeX & QuackJS stream extraction and serialization models
-keep class com.metrolist.innertubex.** { *; }
-keep class com.metrolist.quackjs.** { *; }
-dontwarn com.metrolist.innertubex.**
-dontwarn com.metrolist.quackjs.**
