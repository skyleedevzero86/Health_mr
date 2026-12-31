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
    implementation("io.minio:minio:8.5.17")
    implementation("org.apache.pdfbox:pdfbox:3.0.8")

    testRuntimeOnly("com.h2database:h2")
    testImplementation(platform("org.testcontainers:testcontainers-bom:1.21.2"))
    testImplementation("org.testcontainers:junit-jupiter")
    testImplementation("org.testcontainers:minio")
    testImplementation("org.testcontainers:mysql")
    testImplementation(testFixtures(project(":emr-core")))
}
