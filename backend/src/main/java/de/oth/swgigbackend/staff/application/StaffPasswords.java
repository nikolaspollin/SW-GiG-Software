package de.oth.swgigbackend.staff.application;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Hashes and checks staff passwords, so invitation and own account follow the same rules. */
@Component
public class StaffPasswords {
    // BCrypt hashes at most 72 bytes and Spring Security rejects longer passwords with an exception.
    private static final int MAX_BYTES = 72;

    private final PasswordEncoder passwordEncoder;

    public StaffPasswords(PasswordEncoder passwordEncoder) {
        this.passwordEncoder = passwordEncoder;
    }

    public String hash(String password) {
        if (isTooLong(password))
            throw new PasswordTooLongException();
        return passwordEncoder.encode(password);
    }

    // Invited people cannot sign in yet: nobody knows this random value, and login fails like any wrong password.
    public String unknownPasswordHash() {
        return passwordEncoder.encode(UUID.randomUUID().toString());
    }

    public boolean matches(String password, String hash) {
        return !isTooLong(password) && passwordEncoder.matches(password, hash);
    }

    // Umlauts and other special characters take more than one byte, so the length in characters is not enough.
    private static boolean isTooLong(String password) {
        return password.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES;
    }
}
