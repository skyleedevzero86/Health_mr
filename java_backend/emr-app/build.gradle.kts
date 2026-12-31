plugins {
    `java-library`
    id("org.springframework.boot")
    id("io.spring.dependency-management")
    application
}

application {
    mainClass.set("com.sleekydz86.app.EmrApplication")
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
    implementation(project(":emr-clinical"))
    implementation(project(":emr-finance"))
    implementation(project(":emr-support"))
    implementation(project(":emr-fhir"))
    implementation(project(":emr-care"))

    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("io.micrometer:micrometer-registry-prometheus")
    implementation("org.springdoc:springdoc-openapi-starter-webmvc-ui:3.0.2")

    testRuntimeOnly("com.h2database:h2")
    testImplementation("org.apache.pdfbox:pdfbox:3.0.8")
    testImplementation("ca.uhn.hapi.fhir:hapi-fhir-structures-r4:8.10.1")
    testImplementation("ca.uhn.hapi.fhir:hapi-fhir-validation:8.10.1")
    testImplementation("ca.uhn.hapi.fhir:hapi-fhir-validation-resources-r4:8.10.1")
    testImplementation("ca.uhn.hapi.fhir:hapi-fhir-caching-caffeine:8.10.1")
    testImplementation("io.minio:minio:8.5.17")
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation(platform("org.testcontainers:testcontainers-bom:1.21.2"))
    testImplementation("org.testcontainers:junit-jupiter")
    testImplementation("org.testcontainers:mysql")
    testImplementation(testFixtures(project(":emr-core")))
}
