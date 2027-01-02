plugins {
    `java-library`
    id("org.springframework.boot")
    id("io.spring.dependency-management")
}

tasks.named("bootJar") {
    enabled = false
}

tasks.named("jar") {
    enabled = true
}

dependencies {
    implementation(project(":emr-core"))
    implementation(project(":emr-domain"))
    implementation(project(":emr-clinical"))
    implementation(project(":emr-finance"))
    implementation(project(":emr-support"))
    implementation(project(":emr-fhir"))
    implementation("ca.uhn.hapi.fhir:hapi-fhir-base:8.10.1")
    implementation("ca.uhn.hapi.fhir:hapi-fhir-structures-r4:8.10.1")
    testImplementation("io.minio:minio:8.5.17")
    implementation("org.apache.pdfbox:pdfbox:3.0.8")

    testRuntimeOnly("com.h2database:h2")
    testImplementation("ca.uhn.hapi.fhir:hapi-fhir-validation:8.10.1")
    testImplementation("ca.uhn.hapi.fhir:hapi-fhir-validation-resources-r4:8.10.1")
    testImplementation("ca.uhn.hapi.fhir:hapi-fhir-caching-caffeine:8.10.1")
    testImplementation(platform("org.testcontainers:testcontainers-bom:1.21.2"))
    testImplementation("org.testcontainers:junit-jupiter")
    testImplementation("org.testcontainers:minio")
    testImplementation("org.testcontainers:mysql")
    testImplementation(testFixtures(project(":emr-core")))
}
