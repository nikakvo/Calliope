# JNI: native code calls into and is bound to these classes by name
-keep class com.nikakvo.calliope.engine.PiperNative { *; }
-keep class com.nikakvo.calliope.engine.LidNative { *; }
-keep class com.nikakvo.calliope.engine.GlasNative { *; }
-keep class com.nikakvo.calliope.engine.TinyNative { *; }

# Belarusian rules: methods are found by their annotations, rule files by the class names
-keepattributes RuntimeVisibleAnnotations
-keep class org.alex73.fanetyka.** { *; }
