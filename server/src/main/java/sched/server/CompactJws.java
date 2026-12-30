package sched.server;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.PrivateKey;
import java.security.Signature;
import java.util.Base64;

/**
 * Firma de los tokens que el propio servidor fabrica para sí mismo (calentamiento y entrenamiento AOT), cada uno con
 * su llave desechable.
 */
final class CompactJws {

    private CompactJws() {
    }

    /** JWS compacto EdDSA: {@code base64url(header).base64url(payload).base64url(firma)}. */
    static String sign(PrivateKey key, byte[] header, byte[] payload) throws GeneralSecurityException {
        String input = b64(header) + "." + b64(payload);
        Signature signer = Signature.getInstance("Ed25519");
        signer.initSign(key);
        signer.update(input.getBytes(StandardCharsets.US_ASCII));
        return input + "." + b64(signer.sign());
    }

    private static String b64(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
