package com.sumanth.ledgercore.service;

import com.sumanth.ledgercore.dto.CustomerLoginRequest;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Service
public class CustomerLoginService {
    private final JdbcTemplate db;
    private final PasswordEncoder encoder;

    public CustomerLoginService(JdbcTemplate db, PasswordEncoder encoder) {
        this.db = db;
        this.encoder = encoder;
    }

    @Transactional
    @PreAuthorize("hasRole('ADMIN')")
    public Map<String,Object> link(long id, CustomerLoginRequest request) {
        if (id < 1 || "admin".equals(request.username()))
            throw new ResponseStatusException(BAD_REQUEST);
        String hash = encoder.encode(request.password());
        var rows = db.queryForList("SELECT user_id FROM customers WHERE customer_id=? FOR UPDATE", Long.class, id);
        if (rows.isEmpty()) throw new ResponseStatusException(NOT_FOUND);
        if (rows.get(0) != null) throw new ResponseStatusException(CONFLICT);
        try {
            db.update("INSERT INTO app_users(username,password_hash,user_role) VALUES(?,?,'CUSTOMER')",
                    request.username(), hash);
        } catch (DuplicateKeyException ex) {
            throw new ResponseStatusException(CONFLICT);
        }
        int updated = db.update("""
                UPDATE customers SET user_id=(SELECT user_id FROM app_users WHERE username=?)
                WHERE customer_id=? AND user_id IS NULL
                """, request.username(), id);
        if (updated != 1) throw new ResponseStatusException(CONFLICT);
        return Map.of("customerId", id, "username", request.username(), "role", "CUSTOMER");
    }
}
