package com.cqust.campus.ai.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * API Key 落库加密：AES-256-GCM 往返、随机 IV 与密钥变更容错。
 */
class AgentConfigCryptoTest {

    private static final String SECRET = "unit-test-jwt-secret-0123456789abcdef";

    @Test
    void encryptThenDecryptRoundTrip() {
        String encrypted = AgentConfigCrypto.encrypt("sk-plain-key-123456", SECRET);
        assertTrue(encrypted.startsWith("enc:v1:"));
        assertFalse(encrypted.contains("sk-plain-key-123456"));
        assertEquals("sk-plain-key-123456", AgentConfigCrypto.decrypt(encrypted, SECRET));
    }

    @Test
    void samePlainProducesDifferentCiphertexts() {
        String first = AgentConfigCrypto.encrypt("sk-same-key-000000", SECRET);
        String second = AgentConfigCrypto.encrypt("sk-same-key-000000", SECRET);
        assertNotEquals(first, second);
        assertEquals("sk-same-key-000000", AgentConfigCrypto.decrypt(first, SECRET));
        assertEquals("sk-same-key-000000", AgentConfigCrypto.decrypt(second, SECRET));
    }

    @Test
    void wrongSecretOrCorruptedPayloadReturnsNull() {
        String encrypted = AgentConfigCrypto.encrypt("sk-plain-key-123456", SECRET);
        assertNull(AgentConfigCrypto.decrypt(encrypted, "another-secret"));
        assertNull(AgentConfigCrypto.decrypt("enc:v1:AAAA", SECRET));
        assertNull(AgentConfigCrypto.decrypt("enc:v1:!!!not-base64!!!", SECRET));
    }

    @Test
    void legacyPlainValueReturnedAsIs() {
        assertEquals("plain-legacy", AgentConfigCrypto.decrypt("plain-legacy", SECRET));
        assertFalse(AgentConfigCrypto.isEncrypted("plain-legacy"));
        assertTrue(AgentConfigCrypto.isEncrypted(AgentConfigCrypto.encrypt("x", SECRET)));
    }
}
