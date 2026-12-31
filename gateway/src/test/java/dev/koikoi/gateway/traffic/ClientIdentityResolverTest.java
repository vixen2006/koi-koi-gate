package dev.koikoi.gateway.traffic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import dev.koikoi.gateway.challenge.PassTokenService;
import java.net.InetSocketAddress;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpCookie;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;

class ClientIdentityResolverTest {

    @Test
    void prefersTheIssuedCookieWhenTheHeaderDiffers() {
        PassTokenService passTokenService = mock(PassTokenService.class);
        when(passTokenService.bindingHash("127.0.0.1", "cookie-session")).thenReturn("cookie-binding");
        ClientIdentityResolver resolver =
                new ClientIdentityResolver(new ClientIpResolver(""), passTokenService);
        var request = MockServerHttpRequest.get("/")
                .remoteAddress(new InetSocketAddress("127.0.0.1", 12345))
                .cookie(new HttpCookie("KOI_SESSION", "cookie-session"))
                .header("X-KoiKoi-Session", "header-session")
                .build();

        ResolvedClientIdentity identity = resolver.resolve(request, false);

        assertThat(identity.sessionId()).isEqualTo("cookie-session");
        assertThat(identity.bindingHash()).isEqualTo("cookie-binding");
        assertThat(identity.issueSessionCookie()).isFalse();
        assertThat(identity.generatedSession()).isFalse();
    }

    @Test
    void createsABoundSessionWhenAChallengeNeedsOne() {
        PassTokenService passTokenService = mock(PassTokenService.class);
        when(passTokenService.bindingHash(eq("127.0.0.1"), anyString())).thenReturn("generated-binding");
        ClientIdentityResolver resolver =
                new ClientIdentityResolver(new ClientIpResolver(""), passTokenService);
        var request = MockServerHttpRequest.get("/")
                .remoteAddress(new InetSocketAddress("127.0.0.1", 12345))
                .build();

        ResolvedClientIdentity identity = resolver.resolve(request, true);

        assertThat(identity.sessionId()).matches(
                "[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}");
        assertThat(identity.bindingHash()).isEqualTo("generated-binding");
        assertThat(identity.issueSessionCookie()).isTrue();
        assertThat(identity.generatedSession()).isTrue();
    }
}
