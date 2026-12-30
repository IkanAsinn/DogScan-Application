# Called from native code through JNI.
-keep class org.opencv.** { *; }
-keep class ai.onnxruntime.** { *; }
# ML Kit creates these by name, and its own rules do not keep their constructors.
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }
# Optional JPEG 2000 decoder that PdfBox only uses when it is present.
-dontwarn com.gemalto.jp2.**
