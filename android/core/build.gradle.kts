import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.serialization")
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        // v1.71.0 (A6): a new warning in our own code fails the build, just like an error.
        allWarningsAsErrors.set(true)
    }
}

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    // M2 PR-A: BouncyCastle lightweight (org.bouncycastle.crypto.*) behind the SyncCurveOps seam; exact pin, no JCE registration.
    implementation("org.bouncycastle:bcprov-jdk18on:1.87")

    testImplementation(kotlin("test"))
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0")
}

tasks.test {
    useJUnit()
    // v1.48.0 (A7): the nightly workflow gives a new seed and a larger scale to the fuzz tests (FuzzRun); an ordinary
    // run passes nothing and every fuzz test keeps its fixed seed.
    for (name in listOf("openconnect.fuzz.seed", "openconnect.fuzz.scale")) {
        providers.gradleProperty(name).orNull?.let { systemProperty(name, it) }
    }
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

// v1.49.0 (A8): mutation tests with PIT on the insight calculations. PIT changes the compiled code one small thing at a
// time (a < becomes <=, a + becomes -, a return becomes a constant) and runs the tests against each change; a change
// no test notices is a "survivor", a line the tests run without checking. Run it with `./gradlew :core:mutationTest`;
// the report lands in core/build/reports/pitest/ and the task fails below the threshold. It is not part of `check`, but
// android.yml runs it on every pull request: on these classes it takes well under a minute.
val pitest: Configuration = configurations.create("pitest")

dependencies {
    pitest("org.pitest:pitest-command-line:1.30.2")
}

/** The calculations whose numbers people read as advice: a silent mistake there misleads, so their tests must bite. */
val mutationTargets = listOf(
    "nl.tufein.openconnect.core.SleepRegularity*",
    "nl.tufein.openconnect.core.SleepConsistency*",
    "nl.tufein.openconnect.core.RampRate*",
    "nl.tufein.openconnect.core.HrvBand*",
    "nl.tufein.openconnect.core.TrainingLoad*",
    "nl.tufein.openconnect.core.Readiness*",
)

/**
 * The lowest mutation score (killed mutants in percent) the task accepts. Measured at v1.49.0: 85 before the boundary
 * tests in InsightBoundariesTest, 91 after; 88 leaves room for a new class to start a little lower. Raise it, never lower it.
 */
val mutationThreshold = providers.gradleProperty("openconnect.mutation.threshold").orElse("88").get()

tasks.register<JavaExec>("mutationTest") {
    group = "verification"
    description = "Mutation tests (PIT) on the insight calculations; report in build/reports/pitest"
    dependsOn(tasks.named("testClasses"))
    val sourceSets = project.extensions.getByType<SourceSetContainer>()
    val reportDir = layout.buildDirectory.dir("reports/pitest")
    mainClass.set("org.pitest.mutationtest.commandline.MutationCoverageReport")
    classpath = pitest + sourceSets["test"].runtimeClasspath
    outputs.dir(reportDir)
    // A10: hoist everything the argument provider captures into plain strings here. Referencing script values or
    // `project` inside the provider cannot be serialised for the configuration cache (the provider then fails
    // with "this.this$0 is null" when the cached configuration is read back).
    val reportPath = reportDir.get().asFile.path
    val targetClassesArg = mutationTargets.joinToString(",")
    val sourceDirPath = project.file("src/main/kotlin").path
    val thresholdArg = mutationThreshold
    argumentProviders.add(CommandLineArgumentProvider {
        listOf(
            "--reportDir", reportPath,
            "--targetClasses", targetClassesArg,
            "--excludedClasses", "*Test,*Test\$*",
            "--targetTests", "nl.tufein.openconnect.core.*Test",
            // the fuzz tests prove "no crash", not "the right number", and take most of the time
            "--excludedTestClasses", "*FuzzTest",
            "--sourceDirs", sourceDirPath,
            "--outputFormats", "HTML,XML",
            "--timestampedReports", "false",
            "--threads", "4",
            "--mutationThreshold", thresholdArg,
            // Kotlin's own null checks and generated code give mutants no test could ever kill; leave them out
            "--avoidCallsTo", "kotlin.jvm.internal",
            "--excludedMethods", "toString,hashCode,equals,copy,component*",
        )
    })
}
