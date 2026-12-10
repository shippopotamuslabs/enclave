plugins {
    id("org.jetbrains.kotlin.jvm")
}

group = "com.browntowndev.enclave"
version = "1.0.0"

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    api(libs.javax.inject)
}
