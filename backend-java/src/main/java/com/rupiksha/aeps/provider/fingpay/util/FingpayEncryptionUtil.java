package com.rupiksha.aeps.provider.fingpay.util;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Security;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;

@Component
@Slf4j
public class FingpayEncryptionUtil {

    private static final String BC_PROVIDER = "BC";

    static {
        if (Security.getProvider(BC_PROVIDER) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
    }

    @Value("${fingpay.public.key.path}")
    private Resource certFile;

    private PublicKey publicKey;

    @PostConstruct
    public void init() throws Exception {
        try (InputStream is = certFile.getInputStream()) {
            CertificateFactory cf = CertificateFactory.getInstance("X.509");
            Certificate cert = cf.generateCertificate(is);
            publicKey = cert.getPublicKey();
            log.info("✅ Fingpay Public Key Loaded Successfully (algorithm={}, format={})",
                    publicKey.getAlgorithm(), publicKey.getFormat());
        }
    }

    public PublicKey getPublicKey() {
        return publicKey;
    }

    // ⭐ AES SESSION KEY GENERATE (AES-128 using Bouncy Castle provider)
    public SecretKey generateSessionKey() throws Exception {
        KeyGenerator kg = KeyGenerator.getInstance("AES", BC_PROVIDER);
        kg.init(128, new SecureRandom());
        return kg.generateKey();
    }

    // ⭐ BODY ENCRYPTION (AES/ECB/PKCS5Padding using Bouncy Castle provider)
    public String encryptBody(String json, SecretKey key) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/ECB/PKCS5Padding", BC_PROVIDER);
        cipher.init(Cipher.ENCRYPT_MODE, key);
        byte[] encrypted = cipher.doFinal(json.getBytes(StandardCharsets.UTF_8));
        return Base64.getEncoder().encodeToString(encrypted);
    }

    // ⭐ SESSION KEY ENCRYPTION USING FINGPAY PUBLIC KEY (RSA/ECB/PKCS1Padding using Bouncy Castle provider)
    public String encryptSessionKey(SecretKey key) throws Exception {
        Cipher cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding", BC_PROVIDER);
        cipher.init(Cipher.ENCRYPT_MODE, publicKey);
        return Base64.getEncoder()
                .encodeToString(cipher.doFinal(key.getEncoded()));
    }

    // ⭐ GENERIC SHA256 HASH (SERVICE LEVEL RULE APPLY KARNA)
    public String generateHash(String input) throws Exception {

        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));

        return Base64.getEncoder().encodeToString(digest);
    }

    // ⭐ TIMESTAMP FORMAT REQUIRED BY FINGPAY
    public String timestamp() {

        return LocalDateTime.now()
                .format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss"));
    }
}