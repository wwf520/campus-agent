package com.cqust.campus.ai.config;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Agent 配置敏感值（API Key）落库加密：AES-256-GCM，密钥由 JWT 密钥经 SHA-256 派生。
 * 密文格式 enc:v1:base64(iv || ciphertext || tag)，避免数据库备份或查询结果泄露明文 Key。
 */
public final class AgentConfigCrypto {

    public static final String PREFIX = "enc:v1:";
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int IV_LENGTH = 12;
    private static final int TAG_BITS = 128;
    private static final SecureRandom RANDOM = new SecureRandom();

    private AgentConfigCrypto() {
    }

    public static String encrypt(String plain, String secret) {
        if (plain == null) {
            return null;
        }
        try {
            byte[] iv = new byte[IV_LENGTH];
            RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, deriveKey(secret), new GCMParameterSpec(TAG_BITS, iv));
            byte[] cipherText = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] combined = new byte[iv.length + cipherText.length];
            System.arraycopy(iv, 0, combined, 0, iv.length);
            System.arraycopy(cipherText, 0, combined, iv.length, cipherText.length);
            return PREFIX + Base64.getEncoder().encodeToString(combined);
        } catch (Exception e) {
            throw new IllegalStateException("API Key 加密失败", e);
        }
    }

    /**
     * 解密；密文损坏或密钥不匹配时返回 null（调用方回退环境变量默认值）。
     * 未带前缀的历史纯文本值原样返回。
     */
    public static String decrypt(String stored, String secret) {
        if (stored == null) {
            return null;
        }
        if (!stored.startsWith(PREFIX)) {
            return stored;
        }
        try {
            byte[] combined = Base64.getDecoder().decode(stored.substring(PREFIX.length()));
            if (combined.length <= IV_LENGTH) {
                return null;
            }
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, deriveKey(secret),
                    new GCMParameterSpec(TAG_BITS, combined, 0, IV_LENGTH));
            return new String(cipher.doFinal(combined, IV_LENGTH, combined.length - IV_LENGTH),
                    StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    public static boolean isEncrypted(String value) {
        return value != null && value.startsWith(PREFIX);
    }

    private static SecretKeySpec deriveKey(String secret) throws Exception {
        byte[] raw = (secret == null ? "" : secret).getBytes(StandardCharsets.UTF_8);
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(raw);
        return new SecretKeySpec(digest, "AES");
    }
}
