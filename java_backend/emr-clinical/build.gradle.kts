plugins {
    `java-library`
    id("org.springframework.boot")
    id("io.spring.dependency-management")
    application
}

application {
    mainClass.set("com.sleekydz86.emrclinical.EmrClinicalApplication")
}

tasks.named<org.springframework.boot.gradle.tasks.bundling.BootJar>("bootJar") {
    enabled = true
    archiveClassifier.set("boot")
}

tasks.named<Jar>("jar") {
    enabled = true
}

dependencies {
    implementation(project(":emr-core"))
    implementation(project(":emr-domain"))
    implementation("org.modelmapper:modelmapper:3.1.1")
    implementation("com.clickhouse:clickhouse-jdbc:0.8.6")
    implementation("io.github.resilience4j:resilience4j-circuitbreaker:2.4.0")
    testRuntimeOnly("com.h2database:h2")
    testImplementation(platform("org.testcontainers:testcontainers-bom:1.21.2"))
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.testcontainers:junit-jupiter")
    testImplementation("org.testcontainers:mysql")
    testImplementation("org.testcontainers:clickhouse")
    testImplementation(testFixtures(project(":emr-core")))
}
