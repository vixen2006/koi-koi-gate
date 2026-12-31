package dev.koikoi.gateway.traffic;

import dev.koikoi.gateway.challenge.PassTokenService;
import java.net.InetSocketAddress;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.http.HttpCookie;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
public class ClientIdentityResolver {

    private static final Pattern SESSION_ID_PATTERN = Pattern.compile("[A-Za-z0-9._~-]{1,256}");

    private final ClientIpResolver clientIpResolver;
    private final PassTokenService passTokenService;

    public ClientIdentityResolver(ClientIpResolver clientIpResolver, PassTokenService passTokenService) {
        this.clientIpResolver = clientIpResolver;
        this.passTokenService = passTokenService;
    }

    public ResolvedClientIdentity resolve(ServerHttpRequest request, boolean createSessionIfMissing) {
        InetSocketAddress remoteAddress = request.getRemoteAddress();
        String clientIp = clientIpResolver.resolve(
                remoteAddress == null ? null : remoteAddress.getAddress(),
                request.getHeaders().getFirst("X-Forwarded-For"));

        String headerSessionId = request.getHeaders().getFirst("X-KoiKoi-Session");
        HttpCookie sessionCookie = request.getCookies().getFirst("KOI_SESSION");
        String cookieSessionId = sessionCookie == null ? null : sessionCookie.getValue();
        boolean hasSessionCookie = isSafeSessionId(cookieSessionId);
        String sessionId = hasSessionCookie
                ? cookieSessionId
                : isSafeSessionId(headerSessionId) ? headerSessionId : null;
        boolean generatedSession = false;
        if (sessionId == null && createSessionIfMissing) {
            sessionId = UUID.randomUUID().toString();
            generatedSession = true;
        }

        return new ResolvedClientIdentity(
                clientIp,
                sessionId,
                sessionId == null ? null : passTokenService.bindingHash(clientIp, sessionId),
                !hasSessionCookie,
                generatedSession);
    }

    private static boolean isSafeSessionId(String value) {
        return StringUtils.hasText(value) && SESSION_ID_PATTERN.matcher(value).matches();
    }
}
