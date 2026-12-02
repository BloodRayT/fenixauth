package ru.fenixcraft.auth.security;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URLEncoder;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;

public final class TotpManager {
    private static final String BASE32_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
    private static final SecureRandom RANDOM = new SecureRandom();

    public static String generateSecret() {
        StringBuilder sb = new StringBuilder(16);
        for (int i = 0; i < 16; i++) {
            sb.append(BASE32_CHARS.charAt(RANDOM.nextInt(BASE32_CHARS.length())));
        }
        return sb.toString();
    }

    public static String buildQrUrl(String issuer, String username, String secret) {
        String label = URLEncoder.encode(issuer + ":" + username, StandardCharsets.UTF_8);
        String encIssuer = URLEncoder.encode(issuer, StandardCharsets.UTF_8);
        String otpAuth = "otpauth://totp/" + label + "?secret=" + secret + "&issuer=" + encIssuer;
        return "https://api.qrserver.com/v1/create-qr-code/?size=250x250&data="
                + URLEncoder.encode(otpAuth, StandardCharsets.UTF_8);
    }

    public static boolean verifyCode(String base32Secret, String codeStr) {
        if (codeStr == null || !codeStr.matches("\\d{6}")) return false;
        int code = Integer.parseInt(codeStr);
        long currentBucket = Instant.now().getEpochSecond() / 30L;
        byte[] key = decodeBase32(base32Secret);

        for (long i = -1; i <= 1; i++) {
            if (generateTotp(key, currentBucket + i) == code) {
                return true;
            }
        }
        return false;
    }

    private static int generateTotp(byte[] key, long counter) {
        try {
            byte[] data = ByteBuffer.allocate(8).putLong(counter).array();
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(key, "HmacSHA1"));
            byte[] hash = mac.doFinal(data);
            int offset = hash[hash.length - 1] & 0xF;
            int binary = ((hash[offset] & 0x7F) << 24)
                    | ((hash[offset + 1] & 0xFF) << 16)
                    | ((hash[offset + 2] & 0xFF) << 8)
                    | (hash[offset + 3] & 0xFF);
            return binary % 1_000_000;
        } catch (Exception e) {
            return -1;
        }
    }

    private static byte[] decodeBase32(String secret) {
        String s = secret.toUpperCase().replaceAll("[^A-Z2-7]", "");
        byte[] result = new byte[s.length() * 5 / 8];
        int buffer = 0, bitsLeft = 0, index = 0;
        for (char c : s.toCharArray()) {
            buffer = (buffer << 5) | BASE32_CHARS.indexOf(c);
            bitsLeft += 5;
            if (bitsLeft >= 8) {
                result[index++] = (byte) (buffer >> (bitsLeft - 8));
                bitsLeft -= 8;
            }
        }
        return result;
    }
}
