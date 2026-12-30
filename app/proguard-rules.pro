# Keep app models & data contracts
-keep class com.framedmoto.camera.data.** { *; }
-keep class com.framedmoto.camera.vision.PoseGuide { *; }
-keep class com.framedmoto.camera.vision.PoseFigure { *; }
-keep class com.framedmoto.camera.vision.PosePoint { *; }

# OpenCV JNI bridge
-keep class org.opencv.** { *; }
-dontwarn org.opencv.**

# ML Kit (Face, Object, Image Labeling, Selfie Segmentation, Pose)
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit** { *; }
-dontwarn com.google.mlkit.**

# LiteRT / TensorFlow Lite
-keep class org.tensorflow.lite.** { *; }
-keep class com.google.ai.edge.litert.** { *; }
-dontwarn org.tensorflow.lite.**
-dontwarn com.google.ai.edge.litert.**

# Firebase AI Logic + App Check
-keep class com.google.firebase.** { *; }
-dontwarn com.google.firebase.**

# ExifInterface & Kotlin coroutines
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-dontwarn java.lang.instrument.**
