package com.example.scoring.security;

import com.example.scoring.domain.User;
import com.example.scoring.domain.UserRole;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Date;

/**
 * JWT 生成与解析（jjwt 0.12）。
 */
@Component
public class JwtUtil {

    private static final Logger log = LoggerFactory.getLogger(JwtUtil.class);

    private final SecretKey key;
    private final long expireMillis;

    public JwtUtil(
            @Value("${app.jwt.secret:}") String secret,
            @Value("${app.jwt.expire-minutes:1440}") long expireMinutes) {
        if (secret == null || secret.isBlank()) {
            // 未配置密钥：生成临时随机密钥。源码不内置任何固定密钥（防止被伪造令牌），
            // 代价是重启后所有已签发令牌失效 —— 仅限开发环境接受，生产必须注入 APP_JWT_SECRET。
            byte[] randomKey = new byte[32];
            new SecureRandom().nextBytes(randomKey);
            this.key = Keys.hmacShaKeyFor(randomKey);
            log.warn("未设置 APP_JWT_SECRET，已生成临时随机密钥：重启后所有已签发令牌将失效；生产环境必须注入 ≥32 字节固定强随机密钥");
        } else {
            // HMAC-SHA256 要求密钥 ≥256 位：提前拦截并给出可读提示，避免启动期丢一串 WeakKeyException 栈
            byte[] keyBytes = secret.getBytes(StandardCharsets.UTF_8);
            if (keyBytes.length < 32) {
                throw new IllegalStateException(
                        "APP_JWT_SECRET 至少需要 32 字节（256 位），当前 " + keyBytes.length + " 字节。"
                                + "请通过环境变量注入更长的随机密钥。");
            }
            this.key = Keys.hmacShaKeyFor(keyBytes);
        }
        this.expireMillis = expireMinutes * 60_000L;
    }

    public String generateToken(User user) {
        Date now = new Date();
        Date exp = new Date(now.getTime() + expireMillis);
        return Jwts.builder()
                .subject(String.valueOf(user.getId()))
                .claim("username", user.getUsername())
                .claim("role", user.getRole().name())
                .issuedAt(now)
                .expiration(exp)
                .signWith(key)
                .compact();
    }

    /**
     * 解析令牌，返回 claims；无效/过期抛异常。
     */
    public Claims parse(String token) {
        return Jwts.parser()
                .verifyWith(key)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    public Long getUserId(Claims claims) {
        return Long.valueOf(claims.getSubject());
    }

    public String getUsername(Claims claims) {
        return claims.get("username", String.class);
    }

    public UserRole getRole(Claims claims) {
        return UserRole.valueOf(claims.get("role", String.class));
    }
}
