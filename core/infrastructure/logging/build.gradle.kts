plugins {
    id("org.jetbrains.kotlin.jvm")
}

group = "com.browntowndev.enclave"
version = "1.0.0"

java {
    sourceCompatibility = JavaVersion.VERSION_21
    targetCompatibility = JavaVersion.VERSION_21
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    api(libs.javax.inject)
}
