package com.sleekydz86.app.testsupport;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sleekydz86.core.testsupport.ClickHouseTarget;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

public final class StatisticsLoad {

    private StatisticsLoad() {
    }

    public static void collect(DataSource dataSource, ClickHouseTarget clickHouse) throws Exception {
        clickHouse.clear();
        for (String table : List.of("analytics_payment_daily", "analytics_payment_transaction_hourly")) {
            clickHouse.jdbc().execute("CREATE TABLE IF NOT EXISTS " + table + "_r1 AS " + table);
        }
        Map<String, String> every = Map.of("start", "1970-01-01", "end", "2149-06-06");
        NamedParameterJdbcTemplate source = new NamedParameterJdbcTemplate(dataSource);
        JsonNode loader = loaderQueries();
        for (JsonNode table : loader.path("tables")) {
            List<Map<String, Object>> rows = source.queryForList(table.path(1).asText(), every);
            if (!rows.isEmpty()) {
                List<String> columns = List.copyOf(rows.getFirst().keySet());
                clickHouse.jdbc().batchUpdate("INSERT INTO " + table.path(0).asText() + " (" + String.join(", ", columns) + ") VALUES ("
                        + String.join(", ", Collections.nCopies(columns.size(), "?")) + ")", rows.stream().map(row -> columns.stream()
                        .map(row::get).map(value -> value instanceof java.sql.Date date ? date.toString() : value).toArray()).toList());
            }
        }
        for (Map<String, Object> patient : source.queryForList(loader.path("patients").asText(), every)) {
            clickHouse.jdbc().update("INSERT INTO analytics_treatment_daily (metric_date, intt_cd, department_name, patient_count, "
                    + "treatment_count, total_medical_fee, unique_patient_state) SELECT toDate(?), ?, ?, 0, 0, 0, uniqExactState(toString(?))",
                    patient.get("metric_date").toString(), patient.get("intt_cd"), patient.get("department_name"), patient.get("source_key"));
        }
        clickHouse.jdbc().execute("INSERT INTO etl_job_execution (job_execution_id, job_name, target_date, status, started_at, finished_at) "
                + "SELECT generateUUIDv4(), 'sync_statistics', today(), 'SUCCESS', now(), now()");
        clickHouse.jdbc().update("INSERT INTO analytics_payment_result (basis, read_at, result_no, full_read_at) "
                + "SELECT ?, toUnixTimestamp64Micro(now64(6)), 1, toUnixTimestamp64Micro(now64(6))", loader.path("basis").asText());
    }

    private static JsonNode loaderQueries() throws Exception {
        String script = """
                import ast, json
                from pathlib import Path
                from common.payment_result import PAYMENT_BASIS, result_name
                from common.statistics_tables import VISIT, CATEGORY, DOCTOR_WORK, TASK, RECEIPT
                def read(job, name):
                    body = ast.parse(Path('jobs', job + '.py').read_text('utf-8')).body
                    return next(n.value.value for n in body if isinstance(n, ast.Assign) and n.targets[0].id == name)
                tables = [(t.name, query) for t in (VISIT, CATEGORY, DOCTOR_WORK, TASK) for query in t.queries]
                tables += [(result_name(RECEIPT.name, 1), query) for query in RECEIPT.queries]
                tables.append((result_name('analytics_payment_daily', 1), read('extract_payment_daily', 'EXTRACT_SQL')))
                tables.append(('analytics_treatment_daily', read('extract_treatment_daily', 'EXTRACT_SQL')))
                print(json.dumps(dict(basis=PAYMENT_BASIS, tables=tables, patients=read('extract_treatment_daily', 'PATIENT_KEY_SQL'))))
                """;
        Process loader = new ProcessBuilder(System.getProperty("os.name").startsWith("Windows") ? "python" : "python3", "-B", "-c", script)
                .directory(Path.of("..", "pipeline-python").toFile()).redirectErrorStream(true).start();
        String output = new String(loader.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertThat(loader.waitFor()).as(output).isZero();
        return new ObjectMapper().readTree(output);
    }
}
