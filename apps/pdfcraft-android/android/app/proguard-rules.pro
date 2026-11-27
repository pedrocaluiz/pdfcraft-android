# UniFFI's Kotlin bindings reach the Rust library through JNA, which finds the bindings' native
# functions and structures by reflection: keep both.
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-keep class io.github.artcraftandroid.pdfcraft.core.** { *; }
-dontwarn java.awt.**

# ONNX Runtime resolves the Java types and their native methods by name.
-keep class ai.onnxruntime.** { *; }
