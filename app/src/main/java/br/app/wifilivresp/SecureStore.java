package br.app.wifilivresp;

import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import java.security.KeyStore;
import java.util.LinkedHashMap;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;

/** Local-only Android Keystore, with synchronous one-value migration and no cleartext fallback. */
final class SecureStore {
    private static final String ALIAS = "linkkeep.local.aes.v1";
    private static final LinkedHashMap<String, Cached> cache = new LinkedHashMap<String, Cached>(16, .75f, true) {
        @Override protected boolean removeEldestEntry(java.util.Map.Entry<String, Cached> entry) {
            return size() > 32;
        }
    };
    private static final class Cached {
        final String envelope, value;
        Cached(String envelope, String value) { this.envelope = envelope; this.value = value; }
    }
    private SecureStore() {}

    private static SecretKey key(boolean create) throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        java.security.Key existing = store.getKey(ALIAS, null);
        if (existing instanceof SecretKey) return (SecretKey) existing;
        if (existing != null || !create) throw new IllegalStateException("Keystore key unavailable");
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).setRandomizedEncryptionRequired(true).build());
        return generator.generateKey();
    }

    static synchronized String encode(String scope, String name, String value) {
        try {
            return SecretCipher.seal(key(true), scope + ":" + name, value);
        } catch (Exception unavailable) { throw new IllegalStateException("Armazenamento seguro indisponível", unavailable); }
    }

    static synchronized boolean put(SharedPreferences prefs, String scope, String name, String value) {
        try {
            String raw = encode(scope, name, value);
            if (!prefs.edit().putString(name, raw).commit()) return false;
            cache.put(scope + ":" + name, new Cached(raw, value));
            return true;
        } catch (RuntimeException unavailable) { return false; }
    }

    static synchronized String read(SharedPreferences prefs, String scope, String name, String fallback) {
        String raw = prefs.getString(name, null);
        if (raw == null || raw.isEmpty()) return fallback;
        String id = scope + ":" + name;
        Cached prior = cache.get(id);
        if (prior != null && raw.equals(prior.envelope)) return prior.value;
        try {
            if (raw.startsWith(SecretCipher.PREFIX)) {
                String value = SecretCipher.open(key(false), id, raw);
                cache.put(id, new Cached(raw, value));
                return value;
            }
            // Preserve original data on failure; never use it until migration succeeds.
            String envelope = SecretCipher.seal(key(true), id, raw);
            if (!prefs.edit().putString(name, envelope).commit()) throw new IllegalStateException("Migration write failed");
            cache.put(id, new Cached(envelope, raw));
            return raw;
        } catch (Exception unavailable) {
            throw new IllegalStateException("Armazenamento seguro indisponível", unavailable);
        }
    }

    static synchronized void forget(String scope, String name) { cache.remove(scope + ":" + name); }
}
