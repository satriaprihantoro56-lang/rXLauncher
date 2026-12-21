# The engine bridge (NativePlatformBridge, TouchBridge...) is called from native code (JNI), and calls back into it.
-keep class com.dfdx047.hiddenleaf.engine.** { *; }
