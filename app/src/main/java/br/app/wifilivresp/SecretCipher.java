package br.app.wifilivresp;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/** An authenticated, versioned envelope. No Android dependency for regression tests. */
final class SecretCipher {
    static final String PREFIX = "lkenc1:";
    private SecretCipher() {}
    static String seal(SecretKey key, String scope, String value) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key);
        cipher.updateAAD(scope.getBytes(StandardCharsets.UTF_8));
        byte[] iv = cipher.getIV(), body = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
        if (iv == null || iv.length != 12) throw new GeneralSecurityException("Invalid IV");
        Base64.Encoder encoder = Base64.getEncoder();
        return PREFIX + encoder.encodeToString(iv) + ":" + encoder.encodeToString(body);
    }
    static String open(SecretKey key, String scope, String envelope) throws GeneralSecurityException {
        if (!envelope.startsWith(PREFIX) || envelope.length() > 65536) throw new GeneralSecurityException("Invalid envelope");
        try {
            String[] parts = envelope.substring(PREFIX.length()).split(":", -1);
            if (parts.length != 2) throw new GeneralSecurityException("Invalid envelope");
            byte[] iv = Base64.getDecoder().decode(parts[0]), body = Base64.getDecoder().decode(parts[1]);
            if (iv.length != 12 || body.length < 16) throw new GeneralSecurityException("Invalid envelope");
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, iv));
            cipher.updateAAD(scope.getBytes(StandardCharsets.UTF_8));
            return new String(cipher.doFinal(body), StandardCharsets.UTF_8);
        } catch (IllegalArgumentException invalid) {
            throw new GeneralSecurityException("Invalid envelope", invalid);
        }
    }
}
