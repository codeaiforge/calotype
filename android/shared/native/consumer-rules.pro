# SPDX-License-Identifier: LicenseRef-CodeAIForge-Proprietary
# JNA finds its classes and fields by name from native code.
-keep class com.sun.jna.** { *; }
-keep class * implements com.sun.jna.** { *; }
-dontwarn java.awt.**
# UniFFI's generated bindings are JNA structures and callbacks.
-keep class uniffi.** { *; }
# The JNI symbol Java_com_codeaiforge_calotype_shared_nativebridge_HardwareBuffers_nativeAcquire
# names this class and method.
-keep class com.codeaiforge.calotype.shared.nativebridge.HardwareBuffers { native <methods>; }
