package com.sleekydz86.finance;

import com.sleekydz86.finance.certfee.CertificateFeeEntity;
import com.sleekydz86.finance.parking.ParkingIncidentEntity;
import com.sleekydz86.finance.parking.ParkingPassEntity;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class FinanceIndexDeclarationTest {

    private static final Path MIGRATION_DIR = Path.of("..", "db", "mysql", "migration");
    private static final Pattern KEY = Pattern.compile("(?m)^\\s*(UNIQUE\\s+)?KEY\\s+(\\w+)\\s*\\(([^)]*)\\)");

    private static Set<String> declaredInMigration(String script) throws IOException {
        String sql = Files.readString(MIGRATION_DIR.resolve(script)).replaceAll("(?m)--.*$", "");
        Matcher matcher = KEY.matcher(sql);
        Set<String> keys = new TreeSet<>();
        while (matcher.find()) {
            keys.add(describe(matcher.group(1) != null, matcher.group(2), matcher.group(3)));
        }
        return keys;
    }

    private static Set<String> declaredInEntity(Class<?> entity) {
        Table table = entity.getAnnotation(Table.class);
        Set<String> keys = new TreeSet<>();
        for (UniqueConstraint unique : table.uniqueConstraints()) {
            keys.add(describe(true, unique.name(), String.join(",", unique.columnNames())));
        }
        for (Index index : table.indexes()) {
            keys.add(describe(index.unique(), index.name(), index.columnList()));
        }
        return keys;
    }

    private static String describe(boolean unique, String name, String columns) {
        String normalized = Arrays.stream(columns.split(",")).map(String::trim).collect(Collectors.joining(","));
        return (unique ? "UNIQUE " : "INDEX ") + name + " (" + normalized + ")";
    }

    @Test
    @DisplayName("수수료 엔티티의 색인 선언은 V60 과 이름 컬럼 순서 유일 여부가 같다")
    void certificateFeeEntityMatchesV60() throws IOException {
        // given
        Set<String> migration = declaredInMigration("V60__Create_certificate_fee_table.sql");

        // when
        Set<String> entity = declaredInEntity(CertificateFeeEntity.class);

        // then
        assertThat(migration).as("V60 에서 읽은 키").hasSize(5);
        assertThat(entity).isEqualTo(migration);
    }

    @Test
    @DisplayName("면제권 엔티티의 색인 선언은 V61 과 이름 컬럼 순서 유일 여부가 같다")
    void parkingPassEntityMatchesV61() throws IOException {
        // given
        Set<String> migration = declaredInMigration("V61__Create_parking_exemption_pass_table.sql");

        // when
        Set<String> entity = declaredInEntity(ParkingPassEntity.class);

        // then
        assertThat(migration).as("V61 에서 읽은 키").hasSize(6);
        assertThat(entity).isEqualTo(migration);
    }

    @Test
    @DisplayName("면제권 사고 엔티티의 색인 선언은 V62 와 이름 컬럼 순서 유일 여부가 같다")
    void parkingIncidentEntityMatchesV62() throws IOException {
        // given
        Set<String> migration = declaredInMigration("V62__Create_parking_exemption_incident_table.sql");

        // when
        Set<String> entity = declaredInEntity(ParkingIncidentEntity.class);

        // then
        assertThat(migration).as("V62 에서 읽은 키").hasSize(2);
        assertThat(entity).isEqualTo(migration);
    }

    @Test
    @DisplayName("비교 대상 표 이름도 엔티티와 마이그레이션이 같다")
    void tableNamesMatchMigrationScripts() throws IOException {
        // given
        List<String> scripts = List.of("V60__Create_certificate_fee_table.sql",
                "V61__Create_parking_exemption_pass_table.sql", "V62__Create_parking_exemption_incident_table.sql");
        List<Class<?>> entities = List.of(CertificateFeeEntity.class, ParkingPassEntity.class, ParkingIncidentEntity.class);

        // when
        for (int i = 0; i < scripts.size(); i++) {
            String sql = Files.readString(MIGRATION_DIR.resolve(scripts.get(i)));
            Matcher matcher = Pattern.compile("CREATE TABLE IF NOT EXISTS (\\w+)").matcher(sql);

            // then
            assertThat(matcher.find()).isTrue();
            assertThat(entities.get(i).getAnnotation(Table.class).name()).isEqualTo(matcher.group(1));
        }
    }
}
