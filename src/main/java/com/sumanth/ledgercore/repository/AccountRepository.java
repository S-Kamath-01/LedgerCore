package com.sumanth.ledgercore.repository;

import com.sumanth.ledgercore.entity.Account;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AccountRepository extends JpaRepository<Account, Long> {
    Optional<Account> findByIdAndAccountType(Long id, String accountType);

    @Query(value = """
            SELECT a.* FROM accounts a
            JOIN customers c ON c.customer_id = a.customer_id
            JOIN app_users u ON u.user_id = c.user_id
            WHERE a.account_id = :id AND a.account_type = 'CUSTOMER'
              AND u.username = :username AND u.enabled = 1 AND u.user_role = 'CUSTOMER'
            """, nativeQuery = true)
    Optional<Account> findOwned(@Param("id") Long id, @Param("username") String username);
}
