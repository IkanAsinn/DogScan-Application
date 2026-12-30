plugins { alias(libs.plugins.kotlin.jvm) }

// Plain JVM module: the same OpenCV and ONNX Runtime classes exist on Android and on the desktop,
// so the whole engine is tested on a computer. The app brings the Android builds of both libraries.
dependencies {
    compileOnly(libs.opencv.jvm)
    compileOnly(libs.onnxruntime.jvm)
    testImplementation(libs.opencv.jvm)
    testImplementation(libs.onnxruntime.jvm)
    testImplementation(libs.junit)
}

kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

tasks.test {
    maxHeapSize = "3g"
    systemProperty("dogscan.models", rootProject.file("app/src/main/assets/models").path)
    // Optional: a folder with real photos and reference pictures, kept out of git because photos are private.
    System.getenv("DOGSCAN_REFERENCE")?.let { systemProperty("dogscan.reference", it) }
}
