package jc121f1.services.network;

import java.io.IOException;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.Security;
import java.util.concurrent.Semaphore;

/** Standalone in a dual-homed, unprivileged container. No destination or port comes from the wire. */
public final class RuleRelay {
    private RuleRelay() { }

    public static void main(String[] args) throws IOException {
        // Docker may change endpoint IPs when workloads restart. Never authorize a cached address.
        Security.setProperty("networkaddress.cache.ttl", "0");
        Security.setProperty("networkaddress.cache.negative.ttl", "0");
        String source = args[0];
        String target = args[1];
        int port = Integer.parseInt(args[2]);
        Semaphore sessions = new Semaphore(64);
        // Ask the kernel for the interface facing the source, without sending any packets.
        InetAddress local;
        try (DatagramSocket route = new DatagramSocket()) {
            route.connect(InetAddress.getByName(source), port);
            local = route.getLocalAddress();
        }
        if (local.isAnyLocalAddress() || local.isLoopbackAddress()) {
            throw new IOException("No source bridge");
        }
        // Only owner-mediated transfers require a TCP-ready destination before listening.
        if ("1".equals(System.getenv("MC_PROBE"))) {
            try (Socket probe = new Socket()) {
                probe.connect(new InetSocketAddress(target, port), 3000);
            }
        }
        try (ServerSocket listener = new ServerSocket(port, 64, local)) {
            Files.createFile(Path.of("/tmp/ready"));
            while (true) {
                Socket incoming = listener.accept();
                if (!sessions.tryAcquire()) {
                    incoming.close();
                    continue;
                }
                Thread.startVirtualThread(() -> {
                    try (incoming; Socket outgoing = new Socket()) {
                        if (!incoming.getInetAddress().equals(InetAddress.getByName(source))) {
                            return;
                        }
                        outgoing.connect(new InetSocketAddress(target, port), 5000);
                        Thread response = Thread.startVirtualThread(() -> copy(outgoing, incoming));
                        copy(incoming, outgoing);
                        response.join();
                    } catch (IOException unavailable) {
                        // A missing peer or failed lookup denies this connection.
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    } finally {
                        sessions.release();
                    }
                });
            }
        }
    }

    private static void copy(Socket from, Socket to) {
        try {
            from.getInputStream().transferTo(to.getOutputStream());
            to.shutdownOutput();
        } catch (IOException failed) {
            try {
                to.close();
            } catch (IOException ignored) {
                // The session also closes both sockets on exit.
            }
        }
    }
}
