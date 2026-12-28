package com.sleekydz86.core.file.document.print;

import com.sleekydz86.core.tenant.TenantContext;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.stream.Collectors;

@Component
public class DocumentPrintLog {

    public static final String LOGGER_NAME = "document-print";

    private static final Logger printLog = LoggerFactory.getLogger(LOGGER_NAME);
    private static final Logger log = LoggerFactory.getLogger(DocumentPrintLog.class);
    private static final String UNKNOWN = "확인 안 됨";

    private final ObjectProvider<StaffNameFinder> staffNames;

    public DocumentPrintLog(ObjectProvider<StaffNameFinder> staffNames) {
        this.staffNames = staffNames;
    }

    public void recordPaper(PaperPrintRequest.Paper paper) {
        write("종이 출력", paper.kind().title() + " " + paper.number() + "번", "종이");
    }

    public void recordFile(String fileName, String format) {
        write("파일 저장", fileName, format);
    }

    private void write(String action, String document, String format) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        printLog.info("{} | 병원 {} | 출력한 사람 {} | 문서 {} | 형식 {} | 접속 주소 {}",
                action, oneLine(TenantContext.getTenantId()), oneLine(staff(authentication)),
                oneLine(document), oneLine(format), oneLine(address()));
    }

    private String staff(Authentication authentication) {
        if (authentication == null) {
            return UNKNOWN;
        }
        String number = authentication.getName();
        String roles = authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .map(role -> role.replace("ROLE_", ""))
                .collect(Collectors.joining(" "));
        return name(number) + " 직원번호 " + number + " 역할 " + roles;
    }

    private String name(String number) {
        StaffNameFinder finder = staffNames.getIfAvailable();
        if (finder == null || number == null || !number.matches("[0-9]{1,18}")) {
            return UNKNOWN;
        }
        try {
            return finder.findName(Long.valueOf(number)).orElse(UNKNOWN);
        } catch (RuntimeException exception) {
            log.warn("출력 기록에 넣을 직원 이름을 찾지 못했습니다. 원인 종류: {}", exception.getClass().getSimpleName());
            return UNKNOWN;
        }
    }

    private String address() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            HttpServletRequest request = attributes.getRequest();
            return request.getRemoteAddr();
        }
        return UNKNOWN;
    }

    private String oneLine(String value) {
        return value == null || value.isBlank() ? UNKNOWN : value.replaceAll("[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}|]", " ");
    }
}
