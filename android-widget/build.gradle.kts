plugins {
    id("com.android.application") version "8.7.3" apply false
    id("org.jetbrains.kotlin.android") version "2.0.21" apply false
}

// 外部ビルドディレクトリ（内蔵SSD一時領域）が指定された場合はそこに中間出力を逃がす
val externalBuildRoot = providers.gradleProperty("externalBuildDir").orNull
if (!externalBuildRoot.isNullOrBlank()) {
    layout.buildDirectory.set(file("$externalBuildRoot/root"))
    subprojects {
        layout.buildDirectory.set(file("$externalBuildRoot/${project.name}"))
    }
}
