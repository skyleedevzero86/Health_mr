package com.sleekydz86.support.healthcheckup.service;

import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.file.KoreanText;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.support.healthcheckup.entity.HealthCheckupInstitutionEntity;
import com.sleekydz86.support.healthcheckup.repository.HealthCheckupInstitutionRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.sql.DataSource;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

@Service
@Slf4j
public class HealthCheckupInstitutionImportService {

    private static final String[][] FULL_REGIONS = {
            {"충청북도", "충북"}, {"충청남도", "충남"}, {"전라북도", "전북"},
            {"전라남도", "전남"}, {"경상북도", "경북"}, {"경상남도", "경남"}
    };

    private static final int ROWS_PER_INSERT = 500;
    private static final String INSERT_COLUMNS = "INSERT INTO health_checkup_institution (created_date, last_modified_date, intt_cd, "
            + "region_code, region_name, institution_name, institution_type, address, sido, sigungu, is_active, data_source, data_date) VALUES ";
    private static final List<String> REGION_TITLES = List.of("시도명", "시도");
    private static final List<String> SIGUNGU_TITLES = List.of("시군구명", "시군구");
    private static final List<String> NAME_TITLES = List.of("검진기관명", "요양기관명", "기관명");
    private static final List<String> TYPE_TITLES = List.of("병원구분", "기관유형", "종별", "서비스유형");
    private static final List<String> ADDRESS_TITLES = List.of("주소");

    private final HealthCheckupInstitutionRepository institutionRepository;
    private final RedisTemplate<String, Object> redisTemplate;
    private final JdbcTemplate jdbcTemplate;

    public HealthCheckupInstitutionImportService(HealthCheckupInstitutionRepository institutionRepository,
                                                 RedisTemplate<String, Object> redisTemplate,
                                                 @Qualifier("mysqlDataSource") DataSource dataSource) {
        this.institutionRepository = institutionRepository;
        this.redisTemplate = redisTemplate;
        this.jdbcTemplate = new JdbcTemplate(dataSource);
    }

    @Transactional
    public void importFromCsv(String csvFilePath) {
        try {
            List<HealthCheckupInstitutionEntity> institutions = parseCsvFile(csvFilePath);
            if (institutions.isEmpty()) {
                throw new BusinessException("파일에 넣을 검진기관이 없어 기존 자료를 그대로 둡니다.");
            }

            institutionRepository.deleteAllInBatch();
            insertAll(institutions);
            forgetSearchesAfterCommit();

            log.info("검진기관 정보 데이터 임포트 완료: {}건", institutions.size());
        } catch (Exception e) {
            log.error("CSV 파일 임포트 실패", e);
            throw new RuntimeException("CSV 파일 임포트 실패: " + e.getMessage());
        }
    }

    private void insertAll(List<HealthCheckupInstitutionEntity> institutions) {
        LocalDateTime now = LocalDateTime.now();
        String inttCd = TenantContext.getTenantId();
        for (int from = 0; from < institutions.size(); from += ROWS_PER_INSERT) {
            List<HealthCheckupInstitutionEntity> part = institutions.subList(from, Math.min(from + ROWS_PER_INSERT, institutions.size()));
            List<Object> values = new ArrayList<>(part.size() * 13);
            for (HealthCheckupInstitutionEntity institution : part) {
                values.addAll(Arrays.asList(now, now, inttCd, institution.getRegionCode(), institution.getRegionName(),
                        institution.getInstitutionName(), institution.getInstitutionType(), institution.getAddress(),
                        institution.getSido(), institution.getSigungu(), institution.getIsActive(),
                        institution.getDataSource(), institution.getDataDate()));
            }
            jdbcTemplate.update(INSERT_COLUMNS + String.join(",", Collections.nCopies(part.size(), "(?,?,?,?,?,?,?,?,?,?,?,?,?)")),
                    values.toArray());
        }
    }

    private void forgetSearchesAfterCommit() {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                try {
                    redisTemplate.opsForValue().set(HealthCheckupInstitutionService.CACHE_VERSION_KEY, UUID.randomUUID().toString());
                } catch (RuntimeException e) {
                    log.warn("검진기관 자료는 저장했으나 보관된 검색 결과를 비우지 못해 최대 24시간 옛 결과가 보일 수 있습니다 종류={}",
                            e.getClass().getSimpleName());
                }
            }
        });
    }

    private List<HealthCheckupInstitutionEntity> parseCsvFile(String csvFilePath) {
        List<HealthCheckupInstitutionEntity> institutions = new ArrayList<>();

        try (BufferedReader br = createBufferedReader(csvFilePath)) {
            String title = br.readLine();
            if (title == null) {
                return institutions;
            }
            List<String> titles = Arrays.stream(parseCsvLine(title)).map(String::trim).toList();
            int regionAt = position(titles, REGION_TITLES);
            int sigunguAt = position(titles, SIGUNGU_TITLES);
            int nameAt = position(titles, NAME_TITLES);
            int typeAt = position(titles, TYPE_TITLES);
            int addressAt = position(titles, ADDRESS_TITLES);
            if (nameAt < 0 || typeAt < 0 || (addressAt < 0 && regionAt < 0)) {
                throw new BusinessException("제목 줄에서 기관명과 종별과 주소 또는 시도 칸을 찾지 못해 기존 자료를 그대로 둡니다.");
            }

            String line;
            while ((line = br.readLine()) != null) {
                String[] columns = parseCsvLine(line);
                if (columns.length <= Math.max(Math.max(nameAt, typeAt), Math.max(addressAt, Math.max(regionAt, sigunguAt)))) {
                    continue;
                }
                String region = regionAt < 0 ? "" : columns[regionAt].trim();
                String district = sigunguAt < 0 ? "" : columns[sigunguAt].trim();
                String address = addressAt < 0 ? (region + " " + district).trim() : columns[addressAt].trim();
                String regionName = regionAt < 0 ? address.split(" ")[0] : region;

                institutions.add(HealthCheckupInstitutionEntity.builder()
                        .regionCode(extractRegionCode(regionName))
                        .regionName(regionName)
                        .institutionName(columns[nameAt].trim())
                        .institutionType(columns[typeAt].trim())
                        .address(address)
                        .sido(extractSido(regionName))
                        .sigungu(district.isEmpty() ? extractSigungu(address) : district)
                        .isActive(true)
                        .dataSource("국민건강보험공단")
                        .dataDate(LocalDate.now())
                        .build());
            }
        } catch (IOException e) {
            throw new RuntimeException("CSV 파일 읽기 실패", e);
        }

        return institutions;
    }

    private static int position(List<String> titles, List<String> names) {
        return names.stream().mapToInt(titles::indexOf).filter(at -> at >= 0).findFirst().orElse(-1);
    }

    private String[] parseCsvLine(String line) {
        List<String> columns = new ArrayList<>();
        StringBuilder currentColumn = new StringBuilder();
        boolean inQuotes = false;

        for (char c : line.toCharArray()) {
            if (c == '"') {
                inQuotes = !inQuotes;
            } else if (c == ',' && !inQuotes) {
                columns.add(currentColumn.toString());
                currentColumn = new StringBuilder();
            } else {
                currentColumn.append(c);
            }
        }
        columns.add(currentColumn.toString());

        return columns.toArray(new String[0]);
    }

    static String shortRegion(String address) {
        String trimmed = address.trim();
        for (String[] name : FULL_REGIONS) {
            if (trimmed.startsWith(name[0])) {
                return name[1] + trimmed.substring(name[0].length());
            }
        }
        return trimmed;
    }

    private String extractRegionCode(String regionName) {
        if (regionName == null || regionName.isBlank()) {
            return null;
        }
        String region = shortRegion(regionName);
        if (region.startsWith("서울"))
            return "11";
        if (region.startsWith("부산"))
            return "26";
        if (region.startsWith("대구"))
            return "27";
        if (region.startsWith("인천"))
            return "28";
        if (region.startsWith("광주"))
            return "29";
        if (region.startsWith("대전"))
            return "30";
        if (region.startsWith("울산"))
            return "31";
        if (region.startsWith("세종"))
            return "36";
        if (region.startsWith("경기"))
            return "41";
        if (region.startsWith("강원"))
            return "42";
        if (region.startsWith("충북"))
            return "43";
        if (region.startsWith("충남"))
            return "44";
        if (region.startsWith("전북"))
            return "45";
        if (region.startsWith("전남"))
            return "46";
        if (region.startsWith("경북"))
            return "47";
        if (region.startsWith("경남"))
            return "48";
        if (region.startsWith("제주"))
            return "50";
        return null;
    }

    private String extractSido(String regionName) {
        if (regionName == null || regionName.isBlank()) {
            return "";
        }
        String region = shortRegion(regionName);
        if (region.startsWith("서울"))
            return "서울";
        if (region.startsWith("부산"))
            return "부산";
        if (region.startsWith("대구"))
            return "대구";
        if (region.startsWith("인천"))
            return "인천";
        if (region.startsWith("광주"))
            return "광주";
        if (region.startsWith("대전"))
            return "대전";
        if (region.startsWith("울산"))
            return "울산";
        if (region.startsWith("세종"))
            return "세종";
        if (region.startsWith("경기"))
            return "경기";
        if (region.startsWith("강원"))
            return "강원";
        if (region.startsWith("충북"))
            return "충북";
        if (region.startsWith("충남"))
            return "충남";
        if (region.startsWith("전북"))
            return "전북";
        if (region.startsWith("전남"))
            return "전남";
        if (region.startsWith("경북"))
            return "경북";
        if (region.startsWith("경남"))
            return "경남";
        if (region.startsWith("제주"))
            return "제주";
        return "";
    }

    private String extractSigungu(String address) {
        if (address == null || address.isBlank()) {
            return "";
        }

        String[] parts = address.split(" ");
        if (parts.length >= 2) {
            return parts[1];
        }
        return "";
    }

    private BufferedReader createBufferedReader(String csvFilePath) throws IOException {
        byte[] bytes;
        if (csvFilePath.startsWith("classpath:") || !Paths.get(csvFilePath).isAbsolute()) {
            String resourcePath = csvFilePath.startsWith("classpath:")
                    ? csvFilePath.substring("classpath:".length())
                    : csvFilePath;
            bytes = new ClassPathResource(resourcePath).getContentAsByteArray();
        } else {
            bytes = Files.readAllBytes(Paths.get(csvFilePath));
        }
        return new BufferedReader(new StringReader(KoreanText.decode(bytes)));
    }
}
