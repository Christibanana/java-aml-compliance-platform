package com.example.aml.security;

import io.jsonwebtoken.*;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Service;
import javax.crypto.SecretKey;
import javax.crypto.Mac;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.*;
import java.util.Base64;
import java.util.Date;

@Service
public class JwtService {
    private final JwtProperties properties; private final SecretKey key;
    public JwtService(JwtProperties properties) {
        this.properties=properties;
        if(properties.secret()==null || properties.secret().getBytes(StandardCharsets.UTF_8).length<32) throw new IllegalStateException("AML_JWT_SECRET 至少需要 32 字节");
        this.key=Keys.hmacShaKeyFor(properties.secret().getBytes(StandardCharsets.UTF_8));
    }
    public String issue(String username, String passwordHash) {
        Instant now=Instant.now();
        return Jwts.builder().subject(username).claim("credential", credentialTag(passwordHash)).issuedAt(Date.from(now)).expiration(Date.from(now.plus(Duration.ofMinutes(properties.expirationMinutes())))).signWith(key).compact();
    }
    public String subject(String token) { return Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload().getSubject(); }
    public boolean validFor(String token, String passwordHash) {
        String issuedTag = Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload().get("credential", String.class);
        return issuedTag != null && MessageDigest.isEqual(issuedTag.getBytes(StandardCharsets.UTF_8),
                credentialTag(passwordHash).getBytes(StandardCharsets.UTF_8));
    }
    private String credentialTag(String passwordHash) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            return Base64.getUrlEncoder().withoutPadding().encodeToString(mac.doFinal(passwordHash.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) { throw new IllegalStateException("Unable to bind credential", exception); }
    }
}
