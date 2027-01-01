import java.security.SecureRandom
import java.util.Base64

plugins {
    `java-library`
    id("org.springframework.boot") version "4.0.1" apply false
    id("io.spring.dependency-management") version "1.1.7" apply false
}

allprojects {
    group = "com.sleekydz86"
    version = "0.0.1-SNAPSHOT"

    repositories {
        mavenCentral()
    }
}

val testSecrets = mapOf("ENCRYPTION_SECRET_KEY" to 32, "ENCRYPTION_HMAC_KEY" to 32, "JWT_SECRET" to 64)
    .mapValues { (name, size) ->
        System.getenv("HM_TEST_$name")?.takeIf { it.isNotBlank() }
            ?: Base64.getEncoder().encodeToString(ByteArray(size).also { SecureRandom().nextBytes(it) })
    }

subprojects {
    apply(plugin = "java-library")
    apply(plugin = "org.springframework.boot")
    apply(plugin = "io.spring.dependency-management")
    apply(plugin = "java-test-fixtures")

    java {
        toolchain {
            languageVersion.set(JavaLanguageVersion.of(21))
        }
    }

    tasks.withType<Test> {
        useJUnitPlatform()
    }

    val migrationSqlReaders = setOf("emr-app", "emr-care", "emr-clinical", "emr-core", "emr-fhir", "emr-finance", "emr-support")
    val clickHouseSqlReaders = setOf("emr-clinical")
    val moduleBoundaryReaders = setOf("emr-app")
    val consentFont = rootProject.file("emr-care/src/main/resources/fonts/NanumGothic-Regular.ttf")

    tasks.withType<Test>().configureEach {
        testSecrets.forEach { (name, value) -> environment(name, value) }
        if (project.name != "emr-care" && consentFont.isFile) {
            systemProperty("consent.pdf.font-path", consentFont.absolutePath)
        }
        if (project.name == "emr-app" && name == "test") {
            setForkEvery(1)
            val part = providers.gradleProperty("appTestPart").orNull?.toInt()
            if (part != null) {
                require(part in 1..4) { "appTestPart 는 1부터 4까지입니다." }
                inputs.property("appTestPart", part)
                include(Spec<FileTreeElement> { element ->
                    element.isDirectory || Math.floorMod(element.name.substringBefore('.').substringBefore('$').hashCode(), 4) == part - 1
                })
                reports.junitXml.outputLocation.set(layout.buildDirectory.dir("test-results/test-$part"))
            }
        }
        listOf("DUR_REAL_DIR", "COMPAT_GENERATE", "SQLTUNE_ANOMALY").forEach { name ->
            inputs.property("env.$name", providers.environmentVariable(name).orElse(""))
        }
        if (project.name in migrationSqlReaders) {
            mapOf("migration" to "emr-app/src/main/resources/db/migration/mysql", "upgrade" to "db/upgrade/mysql",
                "rollback" to "db/rollback/mysql").forEach { (name, path) ->
                inputs.dir(rootProject.layout.projectDirectory.dir(path))
                    .withPathSensitivity(PathSensitivity.RELATIVE)
                    .withPropertyName("mysqlSql.$name")
            }
        }
        if (project.name in clickHouseSqlReaders) {
            inputs.dir(rootProject.layout.projectDirectory.dir("pipeline-python/sql/clickhouse"))
                .withPathSensitivity(PathSensitivity.RELATIVE)
                .withPropertyName("clickHouseSql")
        }
        if (project.name in moduleBoundaryReaders) {
            inputs.files(rootProject.subprojects.flatMap { listOf(it.file("build.gradle.kts"), it.file("src/main/java")) })
                .withPathSensitivity(PathSensitivity.RELATIVE)
                .withPropertyName("moduleBoundarySources")
        }
    }

    tasks.named<Test>("test") {
        useJUnitPlatform {
            excludeTags("performance")
        }
    }

    val performanceTest = tasks.register<Test>("performanceTest") {
        description = "Runs tests tagged performance separately from regular regression."
        group = LifecycleBasePlugin.VERIFICATION_GROUP
        val testSourceSet = project.the<SourceSetContainer>()["test"]
        testClassesDirs = testSourceSet.output.classesDirs
        classpath = testSourceSet.runtimeClasspath
        useJUnitPlatform {
            includeTags("performance")
        }
        failOnNoDiscoveredTests.set(false)
        outputs.upToDateWhen { false }
        outputs.doNotCacheIf("performance tests must measure on every run") { true }
        shouldRunAfter(tasks.named("test"))
    }

    tasks.named("check") {
        dependsOn(performanceTest)
    }

    dependencies {
        implementation("org.springframework.boot:spring-boot-starter-web")
        implementation("org.springframework.boot:spring-boot-starter-webflux")

        compileOnly("org.projectlombok:lombok")
        annotationProcessor("org.projectlombok:lombok")
        annotationProcessor("com.querydsl:querydsl-apt:5.1.0:jakarta")
        annotationProcessor("jakarta.annotation:jakarta.annotation-api")
        annotationProcessor("jakarta.persistence:jakarta.persistence-api")

        testImplementation("org.springframework.boot:spring-boot-starter-test")
        testRuntimeOnly("org.junit.platform:junit-platform-launcher")

        testImplementation("org.mockito:mockito-core:5.11.0")
        testImplementation("org.mockito:mockito-junit-jupiter:5.11.0")

        testImplementation("io.rest-assured:rest-assured:5.5.0")
    }
}
