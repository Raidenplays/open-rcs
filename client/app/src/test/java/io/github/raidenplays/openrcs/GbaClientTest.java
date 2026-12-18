package io.github.raidenplays.openrcs;

import static org.junit.Assert.*;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URL;
import java.util.Base64;
import org.junit.Test;

/** Exercises the full Ub bootstrap: 401 challenge -> SIM AKA -> digest -> 200 B-TID -> Ks_NAF. */
public class GbaClientTest {
    // SIM returns the canned success vector regardless of the challenge.
    private static final SimAuthenticator SIM =
            c -> "2wgRIjNEVWZ3iBCqqqqqqqqqqqqqqqqqqqqqELu7u7u7u7u7u7u7u7u7u7s=";

    @Test public void bootstrapsAndDerivesKey() throws Exception {
        byte[] nonce = new byte[36];
        for (int i = 0; i < 32; i++) nonce[i] = (byte) i;
        String nonceB64 = Base64.getEncoder().encodeToString(nonce);

        try (ServerSocket server = new ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))) {
            final String[] seenAuth = new String[2];
            final int[] hit = {0};
            Thread t = new Thread(() -> {
                try {
                    for (int round = 0; round < 2; round++) {
                        try (Socket x = server.accept()) {
                            BufferedReader in = new BufferedReader(
                                    new InputStreamReader(x.getInputStream()));
                            String line, auth = null;
                            while ((line = in.readLine()) != null && !line.isEmpty()) {
                                if (line.toLowerCase().startsWith("authorization:")) auth = line;
                            }
                            seenAuth[hit[0]] = auth;
                            hit[0]++;
                            String resp;
                            if (auth == null) {
                                resp = "HTTP/1.1 401 Unauthorized\r\n"
                                        + "WWW-Authenticate: Digest realm=\"bsf.test\", nonce=\""
                                        + nonceB64 + "\", qop=\"auth\", algorithm=AKAv1-MD5\r\n"
                                        + "Content-Length: 0\r\nConnection: close\r\n\r\n";
                            } else {
                                String body = "<btid>[email protected]</btid>";
                                resp = "HTTP/1.1 200 OK\r\nContent-Length: " + body.length()
                                        + "\r\nConnection: close\r\n\r\n" + body;
                            }
                            x.getOutputStream().write(resp.getBytes("UTF-8"));
                            x.getOutputStream().flush();
                        }
                    }
                } catch (Exception e) { throw new RuntimeException(e); }
            });
            t.start();
            String base = "http://127.0.0.1:" + server.getLocalPort();
            GbaClient.Bootstrap b = new GbaClient(SIM).bootstrap(base,
                    "[email protected]", "rcs-acs-mcc302.jibe.google.com",
                    URL::openConnection);
            t.join();

            assertEquals("[email protected]", b.btid);
            assertEquals(32, b.ksNaf.length);
            assertNull("first request must be unauthenticated", seenAuth[0]);
            assertNotNull("second request must carry the digest", seenAuth[1]);
            assertTrue(seenAuth[1].contains("username=\"[email protected]\""));
            assertTrue(seenAuth[1].contains("response="));
        }
    }
}
