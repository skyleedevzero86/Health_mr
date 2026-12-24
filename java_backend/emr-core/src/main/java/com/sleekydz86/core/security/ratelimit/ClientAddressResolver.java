package com.sleekydz86.core.security.ratelimit;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.web.util.matcher.IpAddressMatcher;
import org.springframework.stereotype.Component;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Collections;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Pattern;

@Component
public class ClientAddressResolver {

    private static final String FORWARDED_FOR = "X-Forwarded-For";
    private static final Pattern IPV4 = Pattern.compile("((25[0-5]|2[0-4]\\d|1?\\d?\\d)(\\.(?!$)|$)){4}");
    private static final Pattern IPV6 = Pattern.compile("[0-9a-fA-F:.]*:[0-9a-fA-F:.]*");

    private final List<IpAddressMatcher> trustedProxies;

    public ClientAddressResolver(RateLimitProperties properties) {
        this.trustedProxies = properties.trustedProxies().stream().map(String::trim)
                .filter(each -> !each.isEmpty()).map(IpAddressMatcher::new).toList();
    }

    public String resolve(HttpServletRequest request) {
        String client = request.getRemoteAddr();
        if (!isTrusted(client)) {
            return bucket(client);
        }
        List<String> hops = Collections.list(request.getHeaders(FORWARDED_FOR)).stream()
                .flatMap(line -> List.of(line.split(",", -1)).stream()).map(String::trim).toList();
        for (int i = hops.size() - 1; i >= 0 && isTrusted(client); i--) {
            if (parse(hops.get(i)) == null) {
                break;
            }
            client = hops.get(i);
        }
        return bucket(client);
    }

    private boolean isTrusted(String address) {
        return parse(address) != null && trustedProxies.stream().anyMatch(proxy -> proxy.matches(address));
    }

    private static String bucket(String address) {
        InetAddress parsed = parse(address);
        if (parsed == null) {
            return String.valueOf(address);
        }
        return parsed instanceof Inet6Address
                ? HexFormat.of().formatHex(parsed.getAddress(), 0, 8) : parsed.getHostAddress();
    }

    private static InetAddress parse(String value) {
        if (value == null || value.length() > 45 || !(IPV4.matcher(value).matches() || IPV6.matcher(value).matches())) {
            return null;
        }
        try {
            return InetAddress.getByName(value);
        } catch (UnknownHostException exception) {
            return null;
        }
    }
}
