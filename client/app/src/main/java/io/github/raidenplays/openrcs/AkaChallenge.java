package io.github.raidenplays.openrcs;

import java.util.Base64;

/**
 * Formats the UMTS-AKA challenge for getIccAuthentication and parses its reply.
 * Challenge blob: len(RAND) | RAND | len(AUTN) | AUTN, base64.
 * Reply: 0xDB | len | RES | len | CK | len | IK (success);
 *        0xDC | len | AUTS (sync failure); anything else is a failure.
 */
public final class AkaChallenge {
    private AkaChallenge() {}

    public static final class Result {
        public final byte[] res, ck, ik, auts;
        public final boolean syncFailure;
        Result(byte[] res, byte[] ck, byte[] ik, byte[] auts, boolean sync) {
            this.res = res; this.ck = ck; this.ik = ik; this.auts = auts; this.syncFailure = sync;
        }
        public boolean ok() { return res != null && ck != null && ik != null; }
    }

    public static String encode(byte[] rand, byte[] autn) {
        if (rand.length > 255 || autn.length > 255) throw new IllegalArgumentException("too long");
        byte[] b = new byte[2 + rand.length + autn.length];
        int i = 0;
        b[i++] = (byte) rand.length;
        System.arraycopy(rand, 0, b, i, rand.length); i += rand.length;
        b[i++] = (byte) autn.length;
        System.arraycopy(autn, 0, b, i, autn.length);
        return Base64.getEncoder().encodeToString(b);
    }

    public static Result parse(String base64Response) {
        if (base64Response == null) throw new IllegalArgumentException("null SIM response");
        byte[] r = Base64.getDecoder().decode(base64Response.trim());
        if (r.length == 0) throw new IllegalArgumentException("empty SIM response");
        int tag = r[0] & 0xFF;
        if (tag == 0xDC) {
            int[] p = {1};
            return new Result(null, null, null, take(r, p), true);
        }
        if (tag != 0xDB) {
            throw new IllegalArgumentException("SIM rejected the challenge (tag 0x"
                    + Integer.toHexString(tag) + ")");
        }
        int[] p = {1};
        byte[] res = take(r, p), ck = take(r, p), ik = take(r, p);
        return new Result(res, ck, ik, null, false);
    }

    private static byte[] take(byte[] r, int[] p) {
        int len = r[p[0]++] & 0xFF;
        if (p[0] + len > r.length) throw new IllegalArgumentException("truncated SIM response");
        byte[] out = new byte[len];
        System.arraycopy(r, p[0], out, 0, len);
        p[0] += len;
        return out;
    }
}
