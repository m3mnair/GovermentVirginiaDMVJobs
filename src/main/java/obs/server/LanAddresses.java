package obs.server;

import java.net.Inet4Address;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;

public final class LanAddresses {
    private LanAddresses() {
    }

    public static List<String> ipv4() {
        List<String> found = new ArrayList<>();
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            if (interfaces == null) {
                return List.of();
            }
            while (interfaces.hasMoreElements()) {
                NetworkInterface nic = interfaces.nextElement();
                if (!nic.isUp() || nic.isLoopback()) {
                    continue;
                }
                String name = nic.getName() == null ? "" : nic.getName();
                if (name.startsWith("docker") || name.startsWith("br-") || name.startsWith("veth")) {
                    continue;
                }
                for (InterfaceAddress address : nic.getInterfaceAddresses()) {
                    if (address.getAddress() instanceof Inet4Address inet
                            && !inet.isLoopbackAddress()
                            && !inet.isLinkLocalAddress()) {
                        found.add(inet.getHostAddress());
                    }
                }
            }
        } catch (Exception ex) {
            return List.of();
        }
        return Collections.unmodifiableList(found);
    }

    public static List<String> httpUrls(int port) {
        List<String> urls = new ArrayList<>();
        for (String address : ipv4()) {
            urls.add("http://" + address + ":" + port + "/");
        }
        return urls;
    }
}
