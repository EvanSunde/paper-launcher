# StatusBarManager is reached by reflection to expand the notification shade.
-keepclassmembers class android.app.StatusBarManager { *; }

# ONNX Runtime: its native code creates and calls these classes through JNI.
-keep class ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**
