package io.github.raidenplays.openrcs;

import static org.junit.Assert.*;
import java.util.Base64;
import org.junit.Test;

public class CryptoTest {
    private static byte[] range(int from, int n) {
        byte[] b = new byte[n];
        for (int i = 0; i < n; i++) b[i] = (byte) (from + i);
        return b;
    }

    @Test public void ksNafMatchesReferenceVector() {
        byte[] rand = range(0, 16), ck = new byte[16], ik = new byte[16];
        java.util.Arrays.fill(ck, (byte) 0xaa);
        java.util.Arrays.fill(ik, (byte) 0xbb);
        byte[] ksNaf = Kdf.ksNaf(ck, ik, rand, "[email protected]",
                "rcs-acs-mcc302.jibe.google.com");
        assertEquals("kYn5b88By7gUWJ/W9B/frm7/Nj6xFKPZKb/GJbVQXO8=", Base64.getEncoder().encodeToString(ksNaf));
    }

    @Test public void akaChallengeRoundTrip() {
        byte[] rand = range(0, 16), autn = range(16, 16);
        assertEquals("EAABAgMEBQYHCAkKCwwNDg8QEBESExQVFhcYGRobHB0eHw==", AkaChallenge.encode(rand, autn));
    }

    @Test public void parsesSimSuccess() {
        AkaChallenge.Result r = AkaChallenge.parse("2wgRIjNEVWZ3iBCqqqqqqqqqqqqqqqqqqqqqELu7u7u7u7u7u7u7u7u7u7s=");
        assertTrue(r.ok());
        assertEquals("1122334455667788", hex(r.res));
        assertEquals(16, r.ck.length);
        assertEquals(16, r.ik.length);
    }

    @Test public void detectsSyncFailure() {
        String auts = Base64.getEncoder().encodeToString(new byte[] {(byte) 0xDC, 2, 1, 2});
        assertTrue(AkaChallenge.parse(auts).syncFailure);
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsBadTag() {
        AkaChallenge.parse(Base64.getEncoder().encodeToString(new byte[] {0x01, 0x02}));
    }

    @Test public void digestMatchesReference() {
        String r = HttpDigest.authorization("btid-123", "cGFzcw==", "bsf.example", "abc123def",
                "GET", "/", "0a4f113b", "00000001", "auth", null, null);
        assertTrue(r.contains("response=\"9536a1a2a4dd563baf9448b4df7ef262\""));
        assertTrue(r.contains("qop=auth") && r.contains("nc=00000001"));
    }

    @Test public void splitsRandAutnFromNonce() {
        byte[] nonce = new byte[36];
        for (int i = 0; i < 32; i++) nonce[i] = (byte) i;
        byte[][] ra = HttpDigest.randAutnFromNonce(Base64.getEncoder().encodeToString(nonce));
        assertEquals(16, ra[0].length);
        assertEquals(0, ra[0][0]);
        assertEquals(16, ra[1][0]);
    }

    private static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(Character.forDigit((x >> 4) & 0xF, 16))
                          .append(Character.forDigit(x & 0xF, 16));
        return s.toString();
    }
}
