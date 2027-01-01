package com.sumanth.ledgercore.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.util.UUID;

@Entity
@Table(name = "ACCOUNTS")
public class Account {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "ACCOUNT_ID")
    private Long id;

    @Column(name = "CUSTOMER_ID")
    private Long customerId;

    @Column(name = "ACCOUNT_NUMBER", nullable = false, unique = true, length = 32)
    private String accountNumber;

    @Column(name = "ACCOUNT_TYPE", nullable = false, length = 12)
    private String accountType;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal balance;

    @Column(nullable = false, length = 12)
    private String status;

    protected Account() {}

    public Account(Long customerId) {
        this.customerId = customerId;
        this.accountNumber = UUID.randomUUID().toString().replace("-", "");
        this.accountType = "CUSTOMER";
        this.balance = new BigDecimal("0.00");
        this.status = "ACTIVE";
    }

    public Long getId() { return id; }
    public Long getCustomerId() { return customerId; }
    public String getAccountNumber() { return accountNumber; }
    public BigDecimal getBalance() { return balance; }
    public String getStatus() { return status; }
}
