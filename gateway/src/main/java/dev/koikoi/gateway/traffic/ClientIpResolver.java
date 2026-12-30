package dev.koikoi.gateway.traffic;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class ClientIpResolver {

    private static final Logger LOGGER = LoggerFactory.getLogger(ClientIpResolver.class);
    private static final Pattern IPV6_CHARACTERS = Pattern.compile("[0-9a-fA-F:.]+");

    private final List<IpNetwork> trustedProxies;

    public ClientIpResolver(@Value("${koikoi.traffic.trusted-proxies:}") String trustedProxyCsv) {
        this.trustedProxies = Arrays.stream(trustedProxyCsv.split(",", -1))
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .map(IpNetwork::parse)
                .toList();
    }

    public String resolve(InetAddress remotePeer, String forwardedFor) {
        if (remotePeer == null) {
            throw new IllegalStateException("Request does not have a remote peer address");
        }

        String peerAddress = withoutZone(remotePeer.getHostAddress());
        if (forwardedFor == null || forwardedFor.isBlank() || !isTrusted(remotePeer)) {
            return peerAddress;
        }

        List<InetAddress> forwardedAddresses = new ArrayList<>();
        try {
            for (String value : forwardedFor.split(",", -1)) {
                forwardedAddresses.add(parseAddress(value.trim()));
            }
        } catch (IllegalArgumentException exception) {
            LOGGER.warn("Ignoring malformed X-Forwarded-For from a configured proxy");
            return peerAddress;
        }

        for (int index = forwardedAddresses.size() - 1; index >= 0; index--) {
            InetAddress candidate = forwardedAddresses.get(index);
            if (!isTrusted(candidate)) {
                return withoutZone(candidate.getHostAddress());
            }
        }
        return peerAddress;
    }

    private boolean isTrusted(InetAddress address) {
        return trustedProxies.stream().anyMatch(network -> network.contains(address));
    }

    private static InetAddress parseAddress(String value) {
        if (value.isEmpty()) {
            throw new IllegalArgumentException("Empty IP address");
        }

        if (value.contains(":")) {
            if (!IPV6_CHARACTERS.matcher(value).matches()) {
                throw new IllegalArgumentException("Invalid IPv6 address");
            }
        } else {
            String[] octets = value.split("\\.", -1);
            if (octets.length != 4) {
                throw new IllegalArgumentException("Invalid IPv4 address");
            }
            for (String octet : octets) {
                if (octet.isEmpty() || !octet.chars().allMatch(Character::isDigit)) {
                    throw new IllegalArgumentException("Invalid IPv4 address");
                }
                int number;
                try {
                    number = Integer.parseInt(octet);
                } catch (NumberFormatException exception) {
                    throw new IllegalArgumentException("Invalid IPv4 address", exception);
                }
                if (number > 255) {
                    throw new IllegalArgumentException("Invalid IPv4 address");
                }
            }
        }

        try {
            return InetAddress.getByName(value);
        } catch (UnknownHostException exception) {
            throw new IllegalArgumentException("Invalid IP address", exception);
        }
    }

    private static String withoutZone(String address) {
        int zoneIndex = address.indexOf('%');
        return zoneIndex >= 0 ? address.substring(0, zoneIndex) : address;
    }

    private record IpNetwork(byte[] address, int prefixLength) {

        private static IpNetwork parse(String value) {
            int separator = value.lastIndexOf('/');
            String addressText = separator >= 0 ? value.substring(0, separator) : value;
            InetAddress address = parseAddress(addressText);
            int maximumPrefix = address.getAddress().length * Byte.SIZE;
            int prefixLength = maximumPrefix;
            if (separator >= 0) {
                try {
                    prefixLength = Integer.parseInt(value.substring(separator + 1));
                } catch (NumberFormatException exception) {
                    throw new IllegalArgumentException("Invalid trusted proxy CIDR: " + value, exception);
                }
            }
            if (prefixLength < 0 || prefixLength > maximumPrefix) {
                throw new IllegalArgumentException("Invalid trusted proxy CIDR: " + value);
            }
            return new IpNetwork(address.getAddress(), prefixLength);
        }

        private boolean contains(InetAddress candidate) {
            byte[] candidateBytes = candidate.getAddress();
            if (address.length != candidateBytes.length) {
                return false;
            }

            for (int index = 0; index < address.length; index++) {
                int bitsToCompare = Math.min(Byte.SIZE, prefixLength - index * Byte.SIZE);
                if (bitsToCompare <= 0) {
                    break;
                }
                int mask = 0xff << (Byte.SIZE - bitsToCompare) & 0xff;
                if ((address[index] & 0xff & mask) != (candidateBytes[index] & 0xff & mask)) {
                    return false;
                }
            }
            return true;
        }
    }
}
