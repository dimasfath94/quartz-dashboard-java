package com.corescheduler.jobs;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

@Service
public class JobCredentialService {

    private static final String CREDENTIALS_KEY = "credentials";
    private static final byte[] AAD_PREFIX = "core-scheduler-job-credential:".getBytes(StandardCharsets.UTF_8);
    private static final int IV_LENGTH = 12;
    private static final int TAG_LENGTH_BITS = 128;
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;
    private final String encryptionKey;

    public JobCredentialService(
            JdbcTemplate jdbcTemplate,
            ObjectMapper objectMapper,
            @Value("${core-scheduler.credentials.encryption-key:}") String encryptionKey) {
        this.jdbcTemplate = jdbcTemplate;
        this.objectMapper = objectMapper;
        this.encryptionKey = encryptionKey;
    }

    public Map<String, String> extractAndRemove(Map<String, Object> parameters) {
        if (parameters == null) {
            throw new IllegalArgumentException("Job parameters must not be null");
        }
        Object value = parameters.remove(CREDENTIALS_KEY);
        if (value == null) {
            return Collections.emptyMap();
        }
        if (!(value instanceof Map)) {
            throw new IllegalArgumentException("Job credentials must be a JSON object");
        }

        Map<String, String> credentials = new HashMap<String, String>();
        Map<?, ?> supplied = (Map<?, ?>) value;
        for (Map.Entry<?, ?> entry : supplied.entrySet()) {
            if (!(entry.getKey() instanceof String)) {
                throw new IllegalArgumentException("Credential names must be strings");
            }
            String name = (String) entry.getKey();
            if (!"username".equals(name) && !"password".equals(name)
                    && !"token".equals(name) && !"apiKey".equals(name)) {
                throw new IllegalArgumentException("Unsupported credential field: " + name);
            }
            Object credential = entry.getValue();
            if (credential != null && !(credential instanceof String)) {
                throw new IllegalArgumentException("Credential values must be strings");
            }
            String text = (String) credential;
            if (text != null && !text.isEmpty()) {
                if (text.length() > 4096) {
                    throw new IllegalArgumentException("Credential values must not exceed 4096 characters");
                }
                credentials.put(name, text);
            }
        }
        return credentials;
    }

    @Transactional
    public void saveIfPresent(String scheduleId, Map<String, String> credentials) {
        if (credentials == null || credentials.isEmpty()) {
            return;
        }
        final byte[] encrypted = encrypt(scheduleId, credentials);
        jdbcTemplate.update("DELETE FROM CORE_SCHEDULER_JOB_CREDENTIAL WHERE SCHEDULE_ID = ?", scheduleId);
        jdbcTemplate.update(
                "INSERT INTO CORE_SCHEDULER_JOB_CREDENTIAL "
                        + "(SCHEDULE_ID, ENCRYPTED_CREDENTIALS, UPDATED_AT_EPOCH_MILLIS) VALUES (?, ?, ?)",
                scheduleId,
                encrypted,
                Long.valueOf(System.currentTimeMillis()));
    }

    public Map<String, String> mergeForUpdate(String scheduleId, Map<String, String> updates) {
        Map<String, String> merged = new HashMap<String, String>(load(scheduleId));
        if (updates == null || updates.isEmpty()) {
            return merged;
        }
        if (updates.containsKey("token")) {
            merged.remove("username");
            merged.remove("password");
            merged.remove("apiKey");
        } else if (updates.containsKey("username") || updates.containsKey("password")) {
            merged.remove("token");
            merged.remove("apiKey");
        } else if (updates.containsKey("apiKey")) {
            merged.remove("token");
            merged.remove("username");
            merged.remove("password");
        }
        merged.putAll(updates);
        return merged;
    }

    public Map<String, String> load(String scheduleId) {
        java.util.List<byte[]> values = jdbcTemplate.query(
                "SELECT ENCRYPTED_CREDENTIALS FROM CORE_SCHEDULER_JOB_CREDENTIAL WHERE SCHEDULE_ID = ?",
                (resultSet, rowNumber) -> resultSet.getBytes(1),
                scheduleId);
        if (values.isEmpty()) {
            return Collections.emptyMap();
        }
        try {
            return objectMapper.readValue(decrypt(scheduleId, values.get(0)),
                    new TypeReference<Map<String, String>>() { });
        } catch (GeneralSecurityException | java.io.IOException exception) {
            throw new IllegalStateException("Stored job credentials could not be decrypted", exception);
        }
    }

    @Transactional
    public void delete(String scheduleId) {
        jdbcTemplate.update("DELETE FROM CORE_SCHEDULER_JOB_CREDENTIAL WHERE SCHEDULE_ID = ?", scheduleId);
    }

    private byte[] encrypt(String scheduleId, Map<String, String> credentials) {
        try {
            byte[] iv = new byte[IV_LENGTH];
            SECURE_RANDOM.nextBytes(iv);
            Cipher cipher = cipher(Cipher.ENCRYPT_MODE, scheduleId, iv);
            byte[] encrypted = cipher.doFinal(objectMapper.writeValueAsBytes(credentials));
            return ByteBuffer.allocate(iv.length + encrypted.length).put(iv).put(encrypted).array();
        } catch (GeneralSecurityException | JsonProcessingException exception) {
            throw new IllegalStateException("Job credentials could not be encrypted", exception);
        }
    }

    private byte[] decrypt(String scheduleId, byte[] encrypted) throws GeneralSecurityException {
        if (encrypted == null || encrypted.length <= IV_LENGTH) {
            throw new GeneralSecurityException("Stored credential data is invalid");
        }
        ByteBuffer data = ByteBuffer.wrap(encrypted);
        byte[] iv = new byte[IV_LENGTH];
        data.get(iv);
        byte[] ciphertext = new byte[data.remaining()];
        data.get(ciphertext);
        return cipher(Cipher.DECRYPT_MODE, scheduleId, iv).doFinal(ciphertext);
    }

    private Cipher cipher(int mode, String scheduleId, byte[] iv) throws GeneralSecurityException {
        byte[] key;
        try {
            key = java.util.Base64.getDecoder().decode(encryptionKey);
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException(
                    "SCHEDULER_CREDENTIALS_ENCRYPTION_KEY must be a Base64-encoded 256-bit key", exception);
        }
        if (key.length != 32) {
            throw new IllegalStateException(
                    "SCHEDULER_CREDENTIALS_ENCRYPTION_KEY must be a Base64-encoded 256-bit key");
        }
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(TAG_LENGTH_BITS, iv));
        ByteBuffer aad = ByteBuffer.allocate(AAD_PREFIX.length + scheduleId.getBytes(StandardCharsets.UTF_8).length);
        aad.put(AAD_PREFIX).put(scheduleId.getBytes(StandardCharsets.UTF_8));
        cipher.updateAAD(aad.array());
        return cipher;
    }
}
