# Called from native code through JNI.
-keep class org.opencv.** { *; }
-keep class ai.onnxruntime.** { *; }
# Optional JPEG 2000 decoder that PdfBox only uses when it is present.
-dontwarn com.gemalto.jpeg2000.**
