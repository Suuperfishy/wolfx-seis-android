package jp.wolfx.seisjs;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.spec.MGF1ParameterSpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.UUID;

import javax.crypto.Cipher;
import javax.crypto.spec.OAEPParameterSpec;
import javax.crypto.spec.PSource;

public final class StationIdentityManager {
    private static final String PREFS = "wolfx_seis_identity";
    private static final String KEY_UUID = "station_uuid";
    private static final String RSA_PUBLIC_KEY =
            "MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAvGCIP4RK74KtAxN0b1uIjnPsqskMrUbnfkfF0XCThnOy88XcbuzEfYmHM1XPvud5Tg+FtEOoPsNAcuUPMqnOcXGy0oaWhB3vy2YiL59Id4HIjCT6kdyGDCCVaMpZWeT1+VCM2FTSjSYhB+oj9KekkEs51zNN7mYZTnn8Kq9PYyl2cuXOGEkrp/8Q1G+K6YQts1irnv/kG2jQsslc+mm4JlOeFzSoKhhhrgn8C3BFw0duxohZUCGU1HzE5sgCH7RzivdoIN9UfjWGEjyO0xlpw4NP0IAoHxIeDrNzJa1UvR93Gp73tLfbpXh0bXSUS+iJCqi6OfT3HdFn6T7+mk3pkQIDAQAB";

    private final SharedPreferences preferences;
    private volatile PublicKey publicKey;

    public StationIdentityManager(Context context) {
        preferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public synchronized String getUuid() {
        String uuid = preferences.getString(KEY_UUID, null);
        if (!isUuid(uuid)) {
            uuid = UUID.randomUUID().toString();
            preferences.edit().putString(KEY_UUID, uuid).apply();
        }
        return uuid;
    }

    public synchronized boolean importUuid(String uuid) {
        if (!isUuid(uuid)) {
            return false;
        }
        preferences.edit().putString(KEY_UUID, uuid.toLowerCase()).apply();
        return true;
    }

    public String getEncryptedUuid(long timestampMillis) throws Exception {
        String plaintextValue = getUuid()
                + "-SeisJS2024PR80-"
                + timestampMillis;
        byte[] plaintext = plaintextValue.getBytes(StandardCharsets.UTF_8);
        Cipher cipher = Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding");
        cipher.init(
                Cipher.ENCRYPT_MODE,
                getPublicKey(),
                new OAEPParameterSpec(
                        "SHA-256",
                        "MGF1",
                        MGF1ParameterSpec.SHA256,
                        PSource.PSpecified.DEFAULT));
        return Base64.encodeToString(cipher.doFinal(plaintext), Base64.NO_WRAP);
    }

    private PublicKey getPublicKey() throws Exception {
        PublicKey result = publicKey;
        if (result != null) {
            return result;
        }
        byte[] encoded = Base64.decode(RSA_PUBLIC_KEY, Base64.DEFAULT);
        result = KeyFactory.getInstance("RSA")
                .generatePublic(new X509EncodedKeySpec(encoded));
        publicKey = result;
        return result;
    }

    public static boolean isUuid(String value) {
        return value != null && value.matches("[0-9a-fA-F]{8}-(?:[0-9a-fA-F]{4}-){3}[0-9a-fA-F]{12}");
    }
}
