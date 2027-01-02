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
    api("org.springframework.boot:spring-boot-starter-web")
    api("org.springframework.boot:spring-boot-starter-security")
    api("org.springframework.boot:spring-boot-starter-data-jpa")
    api("org.springframework.boot:spring-boot-starter-validation")
    api("org.springframework.boot:spring-boot-starter-aop:4.0.0-M1")
    api("org.springframework.boot:spring-boot-starter-mail")
    api("org.springframework.boot:spring-boot-starter-data-redis")

    api("io.jsonwebtoken:jjwt-api:0.12.6")
    api("io.jsonwebtoken:jjwt-impl:0.12.6")
    api("io.jsonwebtoken:jjwt-jackson:0.12.6")

    api("com.github.ulisesbocchio:jasypt-spring-boot-starter:3.0.5")

    api("org.apache.poi:poi:5.2.5")
    api("org.apache.poi:poi-ooxml:5.2.5")
    implementation("org.apache.pdfbox:pdfbox:3.0.8")
    implementation("kr.dogfoot:hwplib:1.1.11")
    implementation("io.minio:minio:8.5.17")

    api("org.apache.commons:commons-lang3:3.14.0")
    api("commons-io:commons-io:2.15.1")

    api("com.fasterxml.jackson.core:jackson-databind")
    api("com.fasterxml.jackson.datatype:jackson-datatype-jsr310")

    api("com.querydsl:querydsl-jpa:5.1.0:jakarta")
    api("com.querydsl:querydsl-core:5.1.0")
    annotationProcessor("com.querydsl:querydsl-apt:5.1.0:jakarta")
    annotationProcessor("jakarta.annotation:jakarta.annotation-api")
    annotationProcessor("jakarta.persistence:jakarta.persistence-api")

    implementation("org.springframework.ai:spring-ai-anthropic:2.0.3")
    implementation("org.springframework.ai:spring-ai-openai:2.0.3")
    implementation("io.github.resilience4j:resilience4j-circuitbreaker:2.4.0")
    implementation("io.github.resilience4j:resilience4j-ratelimiter:2.4.0")
    api("io.micrometer:micrometer-core")

    api("io.swagger.core.v3:swagger-annotations-jakarta:2.2.43")
    api("com.mysql:mysql-connector-j")
    api("org.postgresql:postgresql")

    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("org.springframework.security:spring-security-test")
    testImplementation(platform("org.testcontainers:testcontainers-bom:1.21.2"))
    testImplementation("org.testcontainers:junit-jupiter")
    testImplementation("org.testcontainers:mysql")

    testFixturesImplementation(platform("org.testcontainers:testcontainers-bom:1.21.2"))
    testFixturesImplementation("org.testcontainers:mysql")
    testFixturesImplementation("org.testcontainers:clickhouse")
    testFixturesImplementation("org.junit.jupiter:junit-jupiter-api")
}
