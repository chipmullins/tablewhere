// Pure Kotlin port of PickerCore (spin rules, tally, group logic, food filters).
// No Android dependency, so its JUnit tests run anywhere: ./gradlew :core:test
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
}

// Builds with whatever JDK Android Studio uses (17 or newer) and targets Java 17.
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }

dependencies {
    testImplementation(libs.junit)
}
