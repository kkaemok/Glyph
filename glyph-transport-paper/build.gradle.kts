plugins { alias(libs.plugins.conventions.paperweight) }
dependencies {
    paperweight.paperDevBundle("26.1.2.build.+")
    compileOnly(project(":glyph-core"))
    // Packet regressions run against the same mapped Paper classes used by the transport.
    testImplementation(files(configurations.compileClasspath))
}
// Opt-in conversion benchmark: ./gradlew :glyph-transport-paper:test -Dglyph.codecBench=true
tasks.test {
    System.getProperty("glyph.codecBench")?.let { systemProperty("glyph.codecBench", it) }
    // Minecraft's bootstrap writes logs/ into the working directory; keep it under build/.
    val work = layout.buildDirectory.dir("test-work").get().asFile
    doFirst { work.mkdirs() }
    workingDir = work
}
