plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

tasks.withType<JavaCompile>().configureEach {
    sourceCompatibility = JavaVersion.VERSION_17.toString()
    targetCompatibility = JavaVersion.VERSION_17.toString()
}

// 这个模块是纯 Kotlin，跑得起真单测。会放测试的就它一个：
// 车况枚举方向反着的地方太多（门锁 0=锁、净化 0=开、方向盘 0=开、前除霜开发 2），
// 场景判定全压在这些方向上，靠读代码复核成本太高。
dependencies {
    testImplementation(libs.kotlin.test)
}
