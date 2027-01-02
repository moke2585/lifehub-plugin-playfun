# 玩趣 APK 的 R8 裁剪规则
-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod

# kotlinx.serialization：保留 @Serializable 生成的 $serializer、Companion.serializer() 与枚举项
-keepclassmembers @kotlinx.serialization.Serializable enum * { *; }

-keep,includedescriptorclasses class com.lifehub.plugins.playfun.**$$serializer { *; }
-keepclassmembers class com.lifehub.plugins.playfun.** {
    *** Companion;
}
-keepclasseswithmembers class com.lifehub.plugins.playfun.** {
    kotlinx.serialization.KSerializer serializer(...);
}

-keep,includedescriptorclasses class com.lifehub.plugin.playfun.apk.**$$serializer { *; }
-keepclassmembers class com.lifehub.plugin.playfun.apk.** {
    *** Companion;
}
-keepclasseswithmembers class com.lifehub.plugin.playfun.apk.** {
    kotlinx.serialization.KSerializer serializer(...);
}

-keep,includedescriptorclasses class com.lifehub.pluginapi.**$$serializer { *; }
-keepclassmembers class com.lifehub.pluginapi.** {
    *** Companion;
}
-keepclasseswithmembers class com.lifehub.pluginapi.** {
    kotlinx.serialization.KSerializer serializer(...);
}

-keep,includedescriptorclasses class com.lifehub.app.plugin.runtime.**$$serializer { *; }
-keepclassmembers class com.lifehub.app.plugin.runtime.** {
    *** Companion;
}
-keepclasseswithmembers class com.lifehub.app.plugin.runtime.** {
    kotlinx.serialization.KSerializer serializer(...);
}

-keep class com.lifehub.plugin.playfun.apk.PlayFunApkProvider { *; }
-keep class androidx.core.content.FileProvider { *; }
