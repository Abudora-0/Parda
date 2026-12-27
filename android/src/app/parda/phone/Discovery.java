package app.parda.phone;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.nio.channels.SocketChannel;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;

/** Finds TVs on the local networks. Both searches block for about a second and a half. */
final class Discovery {
    interface Found {
        void found(Tv tv);
    }

    private static final int APP_PORT = 47800;
    private static final long SEARCH_MS = 1500;

    /** TVs with the Parda app open, which answer a UDP broadcast. */
    static void findApps(Found found) throws IOException {
        byte[] question = "PARDA?".getBytes(Protocol.UTF8);
        try (DatagramSocket socket = new DatagramSocket()) {
            socket.setBroadcast(true);
            for (InterfaceAddress network : localNetworks()) {
                socket.send(new DatagramPacket(question, question.length, network.getBroadcast(), APP_PORT));
            }
            List<String> seen = new ArrayList<String>();
            long deadline = System.currentTimeMillis() + SEARCH_MS;
            byte[] buffer = new byte[512];
            long left;
            while ((left = deadline - System.currentTimeMillis()) > 0) {
                DatagramPacket reply = new DatagramPacket(buffer, buffer.length);
                socket.setSoTimeout((int) left);
                try {
                    socket.receive(reply);
                } catch (SocketTimeoutException e) {
                    break;
                }
                Tv tv = parse(new String(buffer, 0, reply.getLength(), Protocol.UTF8),
                        reply.getAddress().getHostAddress());
                if (tv != null && !seen.contains(tv.id)) {
                    seen.add(tv.id);
                    found.found(tv);
                }
            }
        }
    }

    // "PARDA!", id, TCP port and name, one per line.
    static Tv parse(String reply, String host) {
        String[] lines = reply.split("\n");
        if (lines.length < 4 || !lines[0].equals("PARDA!") || !lines[1].matches("[0-9a-fA-F]{16}")) return null;
        try {
            int port = Integer.parseInt(lines[2].trim());
            if (port < 1 || port > 65535) return null;
            return new Tv(Tv.APP, lines[1], lines[3].trim(), host, port);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** TVs with ADB debugging on: anything that accepts a connection on port 5555. */
    static void findAdb(Found found) throws IOException {
        try (Selector selector = Selector.open()) {
            List<SocketChannel> channels = new ArrayList<SocketChannel>();
            try {
                for (InterfaceAddress network : localNetworks()) {
                    byte[] address = network.getAddress().getAddress();
                    int own = address[3] & 0xff;
                    for (int last = 1; last < 255; last++) {
                        if (last == own) continue;
                        address[3] = (byte) last;
                        String host = InetAddress.getByAddress(address).getHostAddress();
                        SocketChannel channel = SocketChannel.open();
                        channels.add(channel);
                        channel.configureBlocking(false);
                        channel.register(selector, SelectionKey.OP_CONNECT, host);
                        try {
                            channel.connect(new InetSocketAddress(host, Tv.ADB_PORT));
                        } catch (IOException e) {
                            channel.close();
                        }
                    }
                }
                collect(selector, found);
            } finally {
                for (SocketChannel channel : channels) channel.close();
            }
        }
    }

    private static void collect(Selector selector, Found found) throws IOException {
        long deadline = System.currentTimeMillis() + SEARCH_MS;
        long left;
        while ((left = deadline - System.currentTimeMillis()) > 0) {
            selector.select(left);
            for (Iterator<SelectionKey> keys = selector.selectedKeys().iterator(); keys.hasNext(); ) {
                SelectionKey key = keys.next();
                keys.remove();
                SocketChannel channel = (SocketChannel) key.channel();
                try {
                    if (channel.finishConnect()) {
                        String host = (String) key.attachment();
                        found.found(new Tv(Tv.ADB, "", host, host, Tv.ADB_PORT));
                    }
                } catch (IOException e) {
                    // nothing listening there
                }
                channel.close();
            }
        }
    }

    // Wi-Fi, Ethernet and hotspot. Mobile data links have no broadcast address, so they drop out.
    private static List<InterfaceAddress> localNetworks() throws SocketException {
        List<InterfaceAddress> networks = new ArrayList<InterfaceAddress>();
        for (NetworkInterface device : Collections.list(NetworkInterface.getNetworkInterfaces())) {
            if (!device.isUp() || device.isLoopback() || device.isPointToPoint()) continue;
            for (InterfaceAddress address : device.getInterfaceAddresses()) {
                InetAddress ip = address.getAddress();
                if (ip instanceof Inet4Address && ip.isSiteLocalAddress() && address.getBroadcast() != null) {
                    networks.add(address);
                }
            }
        }
        return networks;
    }
}
