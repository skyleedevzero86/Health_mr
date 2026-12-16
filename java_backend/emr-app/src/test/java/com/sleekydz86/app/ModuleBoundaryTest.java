package com.sleekydz86.app;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class ModuleBoundaryTest {

    private static final Pattern PROJECT_DEPENDENCY = Pattern.compile(
            "^\\s*(?:implementation|api|compileOnly|runtimeOnly)\\(\\s*project\\(\\s*\":([\\w-]+)\"\\s*\\)\\s*\\)",
            Pattern.MULTILINE);
    private static final Pattern IMPORT = Pattern.compile(
            "^\\s*import\\s+(?:static\\s+)?(com\\.sleekydz86\\.[\\w.]+(?:\\.\\*)?)\\s*;", Pattern.MULTILINE);
    private static final Set<String> EXPECTED_MODULES = Set.of("emr-core", "emr-domain", "emr-clinical",
            "emr-finance", "emr-support", "emr-care", "emr-fhir", "emr-app");
    private static final Pattern PACKAGE = Pattern.compile("^package\\s+([\\w.]+);", Pattern.MULTILINE);
    private static final Path BACKEND_ROOT = Path.of("..");

    @Test
    @DisplayName("실제 백엔드 폴더에서 모든 모듈을 찾아야 나머지 경계 시험이 의미가 있다")
    void backendModulesAreFound() throws IOException {
        // given when
        Map<String, Set<String>> declared = declaredDependencies(BACKEND_ROOT);

        // then
        assertThat(declared.keySet()).containsAll(EXPECTED_MODULES);
        assertThat(declared.get("emr-domain")).contains("emr-core");
    }

    @Test
    @DisplayName("들여쓴 import와 와일드카드 import도 위반으로 잡고 시험 전용 의존과 주석 처리된 의존은 선언으로 세지 않는다")
    void detectsIndentedAndWildcardImportsAndIgnoresTestOnlyDependencies(@TempDir Path root) throws IOException {
        // given
        module(root, "emr-core", "com.sleekydz86.core", List.of(), "package com.sleekydz86.core;\nclass A {}\n");
        module(root, "emr-clinical", "com.sleekydz86.emrclinical", List.of("emr-core"),
                "package com.sleekydz86.emrclinical;\nclass C {}\n");
        module(root, "emr-care", "com.sleekydz86.care", List.of("emr-core"),
                "package com.sleekydz86.care;\n  import com.sleekydz86.emrclinical.C ;\nclass D {}\n");
        module(root, "emr-support", "com.sleekydz86.support", List.of("emr-core"),
                "package com.sleekydz86.support;\nimport com.sleekydz86.emrclinical.*;\nclass E {}\n");
        Files.writeString(root.resolve("emr-support").resolve("build.gradle.kts"),
                "dependencies {\n    implementation(project(\":emr-core\"))\n"
                        + "    testImplementation(project(\":emr-clinical\"))\n"
                        + "    // implementation(project(\":emr-clinical\"))\n}\n");

        // when
        List<String> violations = findViolations(root);

        // then
        assertThat(violations).hasSize(2);
        assertThat(violations).anyMatch(v -> v.contains("emr-care") && v.contains("emr-clinical"));
        assertThat(violations).anyMatch(v -> v.contains("emr-support") && v.contains("emr-clinical"));
    }

    @Test
    @DisplayName("모든 모듈은 build.gradle.kts에 선언한 모듈의 패키지만 가져다 쓴다")
    void modulesImportOnlyDeclaredDependencies() throws IOException {
        // given when
        List<String> violations = findViolations(BACKEND_ROOT);

        // then
        assertThat(violations).isEmpty();
    }

    @Test
    @DisplayName("모듈 의존에 순환이 없다")
    void moduleDependenciesHaveNoCycle() throws IOException {
        // given
        Map<String, Set<String>> declared = declaredDependencies(BACKEND_ROOT);

        // when then
        for (String module : declared.keySet()) {
            assertThat(reaches(declared, module, module, new HashSet<>()))
                    .as("%s 가 자기 자신으로 돌아오는 의존 경로", module).isFalse();
        }
    }

    @Test
    @DisplayName("선언하지 않은 모듈의 패키지를 가져오는 코드를 실제로 위반으로 잡아낸다")
    void detectsUndeclaredImport(@TempDir Path root) throws IOException {
        // given
        module(root, "emr-core", "com.sleekydz86.core", List.of(), "package com.sleekydz86.core;\nclass A {}\n");
        module(root, "emr-domain", "com.sleekydz86.domain", List.of("emr-core"),
                "package com.sleekydz86.domain;\nimport com.sleekydz86.core.A;\nclass B {}\n");
        module(root, "emr-care", "com.sleekydz86.care", List.of("emr-core"),
                "package com.sleekydz86.care;\nimport com.sleekydz86.domain.B;\nclass C {}\n");

        // when
        List<String> violations = findViolations(root);

        // then
        assertThat(violations).hasSize(1);
        assertThat(violations.get(0)).contains("emr-care").contains("emr-domain");
    }

    @Test
    @DisplayName("의존 순환을 실제로 잡아낸다")
    void detectsCycle(@TempDir Path root) throws IOException {
        // given
        module(root, "emr-a", "com.sleekydz86.a", List.of("emr-b"), "package com.sleekydz86.a;\nclass A {}\n");
        module(root, "emr-b", "com.sleekydz86.b", List.of("emr-a"), "package com.sleekydz86.b;\nclass B {}\n");

        // when
        Map<String, Set<String>> declared = declaredDependencies(root);

        // then
        assertThat(reaches(declared, "emr-a", "emr-a", new HashSet<>())).isTrue();
    }

    private static final Set<String> KNOWN_CROSS_MODULE_REPOSITORY_USE = Set.of(
            "emr-care->emr-clinical:TreatmentRepository",
            "emr-care->emr-domain:PatientRepository",
            "emr-care->emr-domain:UserRepository",
            "emr-clinical->emr-domain:BaseRepository",
            "emr-clinical->emr-domain:PatientRepository",
            "emr-clinical->emr-domain:UserRepository",
            "emr-fhir->emr-clinical:DiagnosisCertificateRepository",
            "emr-fhir->emr-clinical:PrescriptionItemRepository",
            "emr-fhir->emr-clinical:TreatmentRepository",
            "emr-fhir->emr-domain:PatientRepository",
            "emr-fhir->emr-domain:UserRepository",
            "emr-fhir->emr-support:ExaminationResultRepository",
            "emr-finance->emr-domain:BaseRepository",
            "emr-support->emr-clinical:TreatmentRepository",
            "emr-support->emr-domain:BaseRepository",
            "emr-support->emr-domain:DepartmentRepository",
            "emr-support->emr-domain:PatientRepository",
            "emr-support->emr-domain:UserRepository");

    @Test
    @DisplayName("다른 모듈의 저장소를 직접 쓰는 곳은 기록된 목록에서 늘어나지 않는다")
    void crossModuleRepositoryUseDoesNotGrow() throws IOException {
        // given when
        Set<String> current = crossModuleRepositoryUse(BACKEND_ROOT);

        // then
        Set<String> added = new HashSet<>(current);
        added.removeAll(KNOWN_CROSS_MODULE_REPOSITORY_USE);
        Set<String> resolved = new HashSet<>(KNOWN_CROSS_MODULE_REPOSITORY_USE);
        resolved.removeAll(current);
        assertThat(added).as("새로 생긴 다른 모듈 저장소 직접 사용. 서비스를 거치거나 목록에 이유와 함께 추가").isEmpty();
        assertThat(resolved).as("이미 해소된 항목. 목록에서 지워서 기준선을 낮출 것").isEmpty();
    }

    @Test
    @DisplayName("다른 모듈 저장소 직접 사용을 실제로 잡아낸다")
    void detectsCrossModuleRepositoryUse(@TempDir Path root) throws IOException {
        // given
        module(root, "emr-domain", "com.sleekydz86.domain", List.of(),
                "package com.sleekydz86.domain.patient.repository;\nclass PatientRepository {}\n");
        module(root, "emr-care", "com.sleekydz86.care", List.of("emr-domain"),
                "package com.sleekydz86.care;\nimport com.sleekydz86.domain.patient.repository.PatientRepository;\nclass C {}\n");

        // when
        Set<String> found = crossModuleRepositoryUse(root);

        // then
        assertThat(found).containsExactly("emr-care->emr-domain:PatientRepository");
    }

    static Set<String> crossModuleRepositoryUse(Path root) throws IOException {
        Map<String, Set<String>> declared = declaredDependencies(root);
        Map<String, String> moduleOfPackage = new HashMap<>();
        Map<String, List<Path>> sources = new HashMap<>();
        for (String module : declared.keySet()) {
            Path javaRoot = root.resolve(module).resolve("src/main/java");
            List<Path> files = new ArrayList<>();
            if (Files.isDirectory(javaRoot)) {
                try (Stream<Path> walk = Files.walk(javaRoot)) {
                    files.addAll(walk.filter(p -> p.toString().endsWith(".java")).toList());
                }
            }
            sources.put(module, files);
            for (Path file : files) {
                Matcher matcher = PACKAGE.matcher(Files.readString(file));
                if (matcher.find()) {
                    moduleOfPackage.putIfAbsent(basePackage(matcher.group(1)), module);
                }
            }
        }
        Set<String> found = new HashSet<>();
        for (Map.Entry<String, List<Path>> entry : sources.entrySet()) {
            for (Path file : entry.getValue()) {
                Matcher matcher = IMPORT.matcher(Files.readString(file));
                while (matcher.find()) {
                    String imported = matcher.group(1);
                    String owner = moduleOfPackage.get(basePackage(imported));
                    String simpleName = imported.substring(imported.lastIndexOf('.') + 1);
                    if (owner != null && !owner.equals(entry.getKey()) && simpleName.endsWith("Repository")) {
                        found.add(entry.getKey() + "->" + owner + ":" + simpleName);
                    }
                }
            }
        }
        return found;
    }

    private static void module(Path root, String name, String basePackage, List<String> dependencies, String source)
            throws IOException {
        Path dir = root.resolve(name);
        Path javaDir = dir.resolve("src/main/java").resolve(basePackage.replace('.', '/'));
        Files.createDirectories(javaDir);
        StringBuilder gradle = new StringBuilder("dependencies {\n");
        for (String dependency : dependencies) {
            gradle.append("    implementation(project(\":").append(dependency).append("\"))\n");
        }
        gradle.append("}\n");
        Files.writeString(dir.resolve("build.gradle.kts"), gradle.toString());
        Files.writeString(javaDir.resolve("Source.java"), source);
    }

    static Map<String, Set<String>> declaredDependencies(Path root) throws IOException {
        Map<String, Set<String>> declared = new HashMap<>();
        try (Stream<Path> children = Files.list(root)) {
            for (Path dir : children.filter(p -> Files.exists(p.resolve("build.gradle.kts"))).toList()) {
                String text = Files.readString(dir.resolve("build.gradle.kts"));
                Set<String> dependencies = new HashSet<>();
                Matcher matcher = PROJECT_DEPENDENCY.matcher(text);
                while (matcher.find()) {
                    dependencies.add(matcher.group(1));
                }
                declared.put(dir.getFileName().toString(), dependencies);
            }
        }
        return declared;
    }

    static boolean reaches(Map<String, Set<String>> declared, String from, String target, Set<String> seen) {
        for (String next : declared.getOrDefault(from, Set.of())) {
            if (next.equals(target)) {
                return true;
            }
            if (seen.add(next) && reaches(declared, next, target, seen)) {
                return true;
            }
        }
        return false;
    }

    static List<String> findViolations(Path root) throws IOException {
        Map<String, Set<String>> declared = declaredDependencies(root);
        Map<String, String> moduleOfPackage = new HashMap<>();
        Map<String, List<Path>> sources = new HashMap<>();
        for (String module : declared.keySet()) {
            Path javaRoot = root.resolve(module).resolve("src/main/java");
            List<Path> files = new ArrayList<>();
            if (Files.isDirectory(javaRoot)) {
                try (Stream<Path> walk = Files.walk(javaRoot)) {
                    files.addAll(walk.filter(p -> p.toString().endsWith(".java")).toList());
                }
            }
            sources.put(module, files);
            for (Path file : files) {
                Matcher matcher = PACKAGE.matcher(Files.readString(file));
                if (matcher.find()) {
                    moduleOfPackage.putIfAbsent(basePackage(matcher.group(1)), module);
                }
            }
        }
        List<String> violations = new ArrayList<>();
        for (Map.Entry<String, List<Path>> entry : sources.entrySet()) {
            String module = entry.getKey();
            for (Path file : entry.getValue()) {
                Matcher matcher = IMPORT.matcher(Files.readString(file));
                while (matcher.find()) {
                    String owner = moduleOfPackage.get(basePackage(matcher.group(1)));
                    if (owner != null && !owner.equals(module) && !declared.get(module).contains(owner)) {
                        violations.add(module + " 이 선언하지 않은 " + owner + " 를 가져옴 " + file.getFileName()
                                + " " + matcher.group(1));
                    }
                }
            }
        }
        return violations;
    }

    private static String basePackage(String fullName) {
        String[] parts = fullName.split("\\.");
        return parts.length < 3 ? fullName : parts[0] + "." + parts[1] + "." + parts[2];
    }
}
