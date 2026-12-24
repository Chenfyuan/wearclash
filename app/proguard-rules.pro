# 内核 AAR 自带的规则已保留 go.** 和 io.github.wearclash.**（gomobile 生成的 JNI 绑定）。
# 这里再保一次，防止 AAR 规则没生效时 JNI 回调的类被裁掉。
-keep class go.** { *; }
-keep class io.github.wearclash.core.** { *; }
# ZXing 里有用不到的可选依赖
-dontwarn com.google.zxing.**
