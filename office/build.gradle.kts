import java.net.URI
import java.security.MessageDigest
import java.util.zip.ZipFile

plugins { alias(libs.plugins.android.library) }

// LibreOffice for Android (MPL-2.0), taken from the official LibreOffice Viewer packages on F-Droid.
// The native library is over 200 MB per CPU type, too large for git, so the build downloads and checks it.
data class Engine(val versionCode: Int, val sha256: String)
val engineVersion = "26.8.4.1"
val engines = mapOf(
    "arm64-v8a" to Engine(139, "17f989dca2296b7293829e37062a28ba84203fa1ad7d3ff8dee60b57d486434c"),
    "armeabi-v7a" to Engine(138, "4c95f39916f780970738e351d7faceb4f4929f7364e4a206c37417beb15e6f34"),
    "x86_64" to Engine(137, "93f4ea079a4ed7e75bfb8b6e834f863456016af676ddf9d231db5b9391e46884"),
)
val abis = providers.gradleProperty("dogscan.abis").getOrElse("arm64-v8a").split(",").map { it.trim() }

abstract class FetchOfficeEngine : DefaultTask() {
    @get:Input abstract val packages: MapProperty<String, String> // ABI -> "versionCode sha256"
    @get:Internal abstract val cache: DirectoryProperty
    @get:OutputDirectory abstract val jniLibs: DirectoryProperty
    @get:OutputDirectory abstract val assets: DirectoryProperty

    @TaskAction
    fun fetch() {
        val libs = jniLibs.get().asFile.apply { deleteRecursively(); mkdirs() }
        val files = assets.get().asFile.apply { deleteRecursively(); mkdirs() }
        packages.get().entries.sortedBy { it.key }.forEachIndexed { index, (abi, value) ->
            val (code, sha) = value.split(" ")
            ZipFile(download(code, sha)).use { zip ->
                for (entry in zip.entries()) {
                    val target = when {
                        entry.isDirectory -> null
                        entry.name.startsWith("lib/$abi/") -> libs.resolve(entry.name.removePrefix("lib/"))
                        // The assets are the same in every package.
                        index == 0 && entry.name.startsWith("assets/") && !entry.name.startsWith("assets/dexopt/") ->
                            files.resolve(entry.name.removePrefix("assets/"))
                        else -> null
                    } ?: continue
                    target.parentFile.mkdirs()
                    zip.getInputStream(entry).use { input -> target.outputStream().use { input.copyTo(it) } }
                }
            }
        }
    }

    private fun download(code: String, sha: String): File {
        val name = "org.documentfoundation.libreoffice_$code.apk"
        val file = cache.get().asFile.apply { mkdirs() }.resolve(name)
        if (file.exists() && hash(file) == sha) return file
        val part = File(file.path + ".part")
        // F-Droid moves older versions from repo/ to archive/.
        val errors = listOf("repo", "archive").mapNotNull { folder ->
            runCatching {
                URI("https://f-droid.org/$folder/$name").toURL().openStream().use { input ->
                    part.outputStream().use { input.copyTo(it) }
                }
                check(hash(part) == sha) { "wrong SHA-256" }
                check(part.renameTo(file)) { "cannot write $file" }
                return file
            }.exceptionOrNull()?.let { "$folder: $it" }
        }
        throw GradleException("Could not download $name: $errors")
    }

    private fun hash(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1 shl 16)
            while (true) { val n = input.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

val fetchOfficeEngine = tasks.register<FetchOfficeEngine>("fetchOfficeEngine") {
    group = "build setup"
    description = "Downloads LibreOffice $engineVersion for Android."
    packages.set(abis.associateWith { abi ->
        val e = engines[abi] ?: throw GradleException("No LibreOffice build for $abi")
        "${e.versionCode} ${e.sha256}"
    })
    cache.set(gradle.gradleUserHomeDir.resolve("caches/dogscan-office"))
    jniLibs.set(layout.buildDirectory.dir("office/jniLibs"))
    assets.set(layout.buildDirectory.dir("office/assets"))
}

android {
    namespace = "com.dogscan.office"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        minSdk = 26
        consumerProguardFiles("consumer-rules.pro")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters += abis }
    }
    packaging { jniLibs.useLegacyPackaging = true }
    // LibreOffice reads these straight from the APK.
    androidResources { noCompress += listOf("rdb", "xcd", "zip") }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

androidComponents.onVariants { variant ->
    variant.sources.jniLibs?.addGeneratedSourceDirectory(fetchOfficeEngine, FetchOfficeEngine::jniLibs)
    variant.sources.assets?.addGeneratedSourceDirectory(fetchOfficeEngine, FetchOfficeEngine::assets)
}

dependencies {
    implementation(libs.coroutines.android)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.junit)
}
