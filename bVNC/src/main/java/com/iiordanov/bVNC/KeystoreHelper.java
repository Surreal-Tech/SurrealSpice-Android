package com.iiordanov.bVNC;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import android.util.Log;

import java.security.KeyStore;
import java.security.SecureRandom;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

public class KeystoreHelper {
    private static final String TAG = "KeystoreHelper";
    private static final String PREFS_NAME = "SurrealSpiceKeystore";
    private static final String KEY_ALIAS = "SurrealSpiceDbKey_v1";
    private static final String PREF_ENCRYPTED_PASSWORD = "encryptedDbPassword";
    private static final String PREF_IV = "dbPasswordIv";
    private static final String PREF_INITIALIZED = "keystoreInitialized";
    private static final String PREF_FALLBACK_PASSWORD = "fallbackDbPassword";
    private static final int GCM_TAG_LENGTH = 128;
    private static final int KEY_SIZE = 256;

    public static boolean isInitialized(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return prefs.getBoolean(PREF_INITIALIZED, false);
    }

    public static String initializeAndGetPassword(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        if (prefs.getBoolean(PREF_INITIALIZED, false)) {
            return retrievePassword(context, prefs);
        }

        try {
            String newPassword = generateRandomPassword();

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                createKeystoreKeyIfNeeded();
                encryptAndStoreWithKeystore(prefs, newPassword);
            } else {
                prefs.edit().putString(PREF_FALLBACK_PASSWORD, newPassword).apply();
            }

            prefs.edit().putBoolean(PREF_INITIALIZED, true).apply();
            Log.i(TAG, "Database encryption password generated and stored.");
            return newPassword;
        } catch (Exception e) {
            Log.e(TAG, "Failed to initialize database encryption: " + e.getMessage());
            return null;
        }
    }

    public static String retrievePassword(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        return retrievePassword(context, prefs);
    }

    private static String retrievePassword(Context context, SharedPreferences prefs) {
        if (!prefs.getBoolean(PREF_INITIALIZED, false)) {
            return null;
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                String encryptedB64 = prefs.getString(PREF_ENCRYPTED_PASSWORD, null);
                String ivB64 = prefs.getString(PREF_IV, null);
                if (encryptedB64 == null || ivB64 == null) return null;

                byte[] encrypted = Base64.decode(encryptedB64, Base64.DEFAULT);
                byte[] iv = Base64.decode(ivB64, Base64.DEFAULT);

                KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
                keyStore.load(null);
                SecretKey key = (SecretKey) keyStore.getKey(KEY_ALIAS, null);
                if (key == null) return null;

                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(GCM_TAG_LENGTH, iv));
                byte[] decrypted = cipher.doFinal(encrypted);
                return new String(decrypted, "UTF-8");
            } else {
                return prefs.getString(PREF_FALLBACK_PASSWORD, null);
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed to retrieve database password: " + e.getMessage());
            return null;
        }
    }

    private static String generateRandomPassword() {
        SecureRandom random = new SecureRandom();
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.encodeToString(bytes, Base64.URL_SAFE | Base64.NO_WRAP);
    }

    private static void createKeystoreKeyIfNeeded() throws Exception {
        KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
        keyStore.load(null);
        if (!keyStore.containsAlias(KEY_ALIAS)) {
            KeyGenerator keyGenerator = KeyGenerator.getInstance(
                    KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            keyGenerator.init(new KeyGenParameterSpec.Builder(KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(KEY_SIZE)
                    .setRandomizedEncryptionRequired(true)
                    .build());
            keyGenerator.generateKey();
            Log.i(TAG, "Keystore key generated.");
        }
    }

    private static void encryptAndStoreWithKeystore(SharedPreferences prefs, String password) throws Exception {
        KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
        keyStore.load(null);
        SecretKey key = (SecretKey) keyStore.getKey(KEY_ALIAS, null);

        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key);
        byte[] iv = cipher.getIV();
        byte[] encrypted = cipher.doFinal(password.getBytes("UTF-8"));

        prefs.edit()
                .putString(PREF_ENCRYPTED_PASSWORD, Base64.encodeToString(encrypted, Base64.DEFAULT))
                .putString(PREF_IV, Base64.encodeToString(iv, Base64.DEFAULT))
                .apply();
    }
}
