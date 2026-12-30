package dev.koikoi.gateway.traffic;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.InetAddress;
import java.net.UnknownHostException;
import org.junit.jupiter.api.Test;

class ClientIpResolverTest {

    private final ClientIpResolver resolver = new ClientIpResolver("10.0.0.0/8");

    @Test
    void ignoresForwardedAddressFromUntrustedPeer() throws UnknownHostException {
        String clientIp = resolver.resolve(
                InetAddress.getByName("203.0.113.4"),
                "198.51.100.27");

        assertThat(clientIp).isEqualTo("203.0.113.4");
    }

    @Test
    void walksForwardedChainFromTheTrustedProxyBackToTheClient() throws UnknownHostException {
        String clientIp = resolver.resolve(
                InetAddress.getByName("10.0.0.2"),
                "198.51.100.27, 10.0.0.10");

        assertThat(clientIp).isEqualTo("198.51.100.27");
    }

    @Test
    void fallsBackToTheSocketPeerWhenForwardedChainIsMalformed() throws UnknownHostException {
        String clientIp = resolver.resolve(
                InetAddress.getByName("10.0.0.2"),
                "attacker.example");

        assertThat(clientIp).isEqualTo("10.0.0.2");
    }

    @Test
    void rejectsInvalidTrustedProxyConfiguration() {
        assertThatThrownBy(() -> new ClientIpResolver("10.0.0.0/99"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
