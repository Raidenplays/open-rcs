package io.github.raidenplays.openrcs;

/**
 * Runs a UMTS-AKA challenge on the SIM. The Android implementation calls
 * TelephonyManager.getIccAuthentication, which needs carrier privileges.
 * A test implementation can return canned vectors.
 */
public interface SimAuthenticator {
    /** @param base64Challenge from AkaChallenge.encode; @return base64 the SIM returns. */
    String authenticate(String base64Challenge);
}
