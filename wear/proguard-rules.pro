# NevBuddy R8 规则。
# 数据层全部是显式 JSON 解析（org.json），没有反射；Compose / Coroutines /
# Lifecycle 自带 consumer 规则。这里只做少量补充。

# 崩溃堆栈可读性
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# 保持构建配置常量（关于页版本号）
-keep class com.Nevkythera.NevBuddyWear.BuildConfig { *; }

# org.json 在部分设备上由 boot classpath 提供
-dontwarn org.json.**

# 方屏虫条的过冲压缩：反射调用 material3 internal 类 OffsetOverscrollEffect 的
# getOverscrollFraction()（照搬 Neva）。R8 会重命名/裁剪 internal 成员，必须 keep
# 该 public 方法名，否则反射 NoSuchMethodException → 过冲压缩静默失效。
-keep class androidx.wear.compose.material3.OffsetOverscrollEffect {
    public float getOverscrollFraction();
}

# 系统返回动画：复用官方 dismiss 分支，反射调用 SwipeToDismissBoxState 的
# getSwipeableState$compose_foundation()（Kotlin internal / JVM public）取出
# SwipeableV2State，再 animateTo(Dismissed)。R8 会重命名 internal 方法，必须 keep 方法名。
-keep class androidx.wear.compose.foundation.SwipeToDismissBoxState {
    public androidx.wear.compose.foundation.SwipeableV2State getSwipeableState$compose_foundation();
}
# animateTo 是 suspend 方法，JVM 签名 animateTo(Object targetValue, float velocity, Continuation)
# 返回值为 Object（suspend 桥接），用 *** 通配返回类型。
-keep class androidx.wear.compose.foundation.SwipeableV2State {
    *** animateTo(...);
}
