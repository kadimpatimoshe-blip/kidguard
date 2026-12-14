package com.kidguard.app.service;

import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import android.util.Log;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

final class HeartbeatSecurePreferences {
    private static final String TAG = "HeartbeatSecurePrefs";
    private static final String KEY_ALIAS = "kidguard.heartbeat.preferences.v1";
    private static final String ENCRYPTED_PREFIX = "encrypted_";
    private static final int IV_SIZE_BYTES = 12;

    private HeartbeatSecurePreferences() {}

    static String getString(
            SharedPreferences preferences,
            String name,
            String defaultValue
    ) {
        String encryptedValue = preferences.getString(ENCRYPTED_PREFIX + name, null);
        if (encryptedValue != null) {
            try {
                return decrypt(encryptedValue);
            } catch (GeneralSecurityException | RuntimeException error) {
                Log.e(TAG, "Unable to decrypt saved heartbeat configuration key " + name + ".", error);
                return defaultValue;
            }
        }

        if (!preferences.contains(name)) return defaultValue;
        String legacyValue = preferences.getString(name, defaultValue);
        if (legacyValue == null) return defaultValue;
        if (putString(preferences, name, legacyValue)) return legacyValue;
        return defaultValue;
    }

    static boolean putString(SharedPreferences preferences, String name, String value) {
        try {
            String encryptedValue = encrypt(value);
            boolean saved = preferences.edit()
                    .putString(ENCRYPTED_PREFIX + name, encryptedValue)
                    .remove(name)
                    .commit();
            if (!saved) Log.e(TAG, "Unable to persist encrypted heartbeat configuration key " + name + ".");
            return saved;
        } catch (GeneralSecurityException | RuntimeException error) {
            Log.e(TAG, "Unable to encrypt heartbeat configuration key " + name + ".", error);
            return false;
        }
    }

    static void remove(SharedPreferences.Editor editor, String... names) {
        for (String name : names) {
            editor.remove(name).remove(ENCRYPTED_PREFIX + name);
        }
    }

    private static String encrypt(String value) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, getKey());
        byte[] iv = cipher.getIV();
        byte[] ciphertext = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
        ByteBuffer encoded = ByteBuffer.allocate(1 + iv.length + ciphertext.length);
        encoded.put((byte) iv.length);
        encoded.put(iv);
        encoded.put(ciphertext);
        return Base64.encodeToString(encoded.array(), Base64.NO_WRAP);
    }

    private static String decrypt(String value) throws GeneralSecurityException {
        byte[] encoded = Base64.decode(value, Base64.NO_WRAP);
        if (encoded.length <= 1) throw new GeneralSecurityException("Invalid encrypted value.");

        ByteBuffer buffer = ByteBuffer.wrap(encoded);
        int ivLength = buffer.get() & 0xff;
        if (ivLength != IV_SIZE_BYTES || buffer.remaining() <= ivLength) {
            throw new GeneralSecurityException("Invalid encrypted value.");
        }
        byte[] iv = new byte[ivLength];
        byte[] ciphertext = new byte[buffer.remaining() - ivLength];
        buffer.get(iv);
        buffer.get(ciphertext);

        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, getKey(), new GCMParameterSpec(128, iv));
        return new String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8);
    }

    private static synchronized SecretKey getKey() throws GeneralSecurityException {
        try {
            KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
            keyStore.load(null);
            if (keyStore.containsAlias(KEY_ALIAS)) {
                SecretKey key = (SecretKey) keyStore.getKey(KEY_ALIAS, null);
                if (key == null) throw new GeneralSecurityException("Heartbeat key is unavailable.");
                return key;
            }

            KeyGenerator generator = KeyGenerator.getInstance(
                    KeyProperties.KEY_ALGORITHM_AES,
                    "AndroidKeyStore"
            );
            generator.init(new KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT
            ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setRandomizedEncryptionRequired(true)
                    .build());
            return generator.generateKey();
        } catch (Exception error) {
            throw new GeneralSecurityException("Unable to access the Android Keystore key.", error);
        }
    }
}
