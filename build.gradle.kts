import java.io.File

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.compose.compiler) apply false
    alias(libs.plugins.kotlin.serialization) apply false
}

fun resolveKtrsExecutable(): String {
    val homeBin = File(System.getProperty("user.home"), ".local/bin/ktrs")
    if (homeBin.isFile && homeBin.canExecute()) return homeBin.absolutePath
    val pathDirs = System.getenv("PATH").orEmpty().split(File.pathSeparator)
    pathDirs
        .map { File(it, "ktrs") }
        .firstOrNull { it.isFile && it.canExecute() }
        ?.let { return it.absolutePath }
    return "ktrs"
}

val ktrsPatterns = listOf("app/src/**/*.kt", "*.kts", "app/*.kts")
val ktrsSources =
    fileTree(layout.projectDirectory) {
        include("app/src/**/*.kt", "*.kts", "app/*.kts", ".editorconfig")
    }

tasks.register<Exec>("ktlintCheck") {
    group = "verification"
    description = "Checks Kotlin formatting and style using native Rust ktrs (~150ms)."
    workingDir = layout.projectDirectory.asFile
    inputs.files(ktrsSources)
    val stampFile = layout.buildDirectory.file("ktrs/ktlintCheck.ok")
    outputs.file(stampFile)
    commandLine(listOf(resolveKtrsExecutable(), "ktlint", "--relative") + ktrsPatterns)
    doLast {
        val out = stampFile.get().asFile
        out.parentFile.mkdirs()
        out.writeText("ok\n")
    }
}

tasks.register<Exec>("ktlintFormat") {
    group = "formatting"
    description = "Formats Kotlin files in place using native Rust ktrs."
    workingDir = layout.projectDirectory.asFile
    commandLine(listOf(resolveKtrsExecutable(), "ktlint", "-F", "--relative") + ktrsPatterns)
}

tasks.register("fastCheck") {
    group = "verification"
    description = "Runs native ktrs ktlintCheck and JVM unit tests without full Android Lint."
    dependsOn("ktlintCheck", ":app:testDebugUnitTest")
}
