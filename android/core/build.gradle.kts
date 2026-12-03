// Pure Kotlin port of PickerCore (spin rules, tally, group logic, food filters).
// No Android dependency, so its JUnit tests run anywhere: ./gradlew :core:test
plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin { jvmToolchain(17) }

dependencies {
    testImplementation(libs.junit)
}
