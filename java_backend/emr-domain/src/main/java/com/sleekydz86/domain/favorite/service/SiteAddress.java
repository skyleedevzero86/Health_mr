package com.sleekydz86.domain.favorite.service;

import com.sleekydz86.core.common.exception.custom.BusinessException;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.regex.Pattern;

@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class SiteAddress {

    private static final Pattern HIDDEN = Pattern.compile("\\p{C}");
    private static final int MAX_PORT = 65535;
    private static final int MAX_LENGTH = 500;

    static String name(String value) {
        String name = value.strip();
        if (name.isEmpty() || HIDDEN.matcher(name).find()) {
            throw new BusinessException("사이트 이름에 쓸 수 없는 글자가 있습니다.");
        }
        return name;
    }

    static String url(String value) {
        String url = value.strip();
        URI uri = parse(url);
        String scheme = uri.getScheme();
        if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
            throw new BusinessException("사이트 주소는 http:// 또는 https:// 로 시작해야 합니다.");
        }
        if (uri.getRawAuthority() != null && uri.getRawAuthority().contains("@")) {
            throw new BusinessException("사이트 주소에 아이디나 비밀번호를 넣을 수 없습니다.");
        }
        if (uri.getHost() == null || uri.getPort() == 0 || uri.getPort() > MAX_PORT) {
            throw new BusinessException("사이트 주소를 확인해 주세요.");
        }
        return normalized(uri);
    }

    private static String normalized(URI uri) {
        String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
        boolean defaultPort = uri.getPort() == ("https".equals(scheme) ? 443 : 80);
        StringBuilder url = new StringBuilder(scheme).append("://").append(uri.getHost().toLowerCase(Locale.ROOT));
        if (uri.getPort() != -1 && !defaultPort) {
            url.append(':').append(uri.getPort());
        }
        url.append(uri.getRawPath().isEmpty() ? "/" : uri.getRawPath());
        if (uri.getRawQuery() != null) {
            url.append('?').append(uri.getRawQuery());
        }
        if (uri.getRawFragment() != null) {
            url.append('#').append(uri.getRawFragment());
        }
        if (url.length() > MAX_LENGTH) {
            throw new BusinessException("사이트 주소는 500자까지 쓸 수 있습니다.");
        }
        return url.toString();
    }

    private static URI parse(String url) {
        if (HIDDEN.matcher(url).find()) {
            throw new BusinessException("사이트 주소를 확인해 주세요.");
        }
        try {
            return new URI(url);
        } catch (URISyntaxException e) {
            throw new BusinessException("사이트 주소를 확인해 주세요.");
        }
    }
}
