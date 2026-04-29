package com.bank.account.model;

import java.math.BigDecimal;
import java.time.Instant;

public class Account {
    private String accountNumber;
    private String customerName;
    private String email;
    private String phone;
    private AccountType accountType;
    private BigDecimal balance;
    private AccountStatus status;
    private Instant createdAt;

    public enum AccountType { SAVINGS, CURRENT, BUSINESS }
    public enum AccountStatus { ACTIVE, SUSPENDED, CLOSED }

    public Account() {}

    public Account(String accountNumber, String customerName, String email,
                   String phone, AccountType accountType, BigDecimal balance) {
        this.accountNumber = accountNumber;
        this.customerName = customerName;
        this.email = email;
        this.phone = phone;
        this.accountType = accountType;
        this.balance = balance;
        this.status = AccountStatus.ACTIVE;
        this.createdAt = Instant.now();
    }

    public String getAccountNumber() { return accountNumber; }
    public void setAccountNumber(String accountNumber) { this.accountNumber = accountNumber; }

    public String getCustomerName() { return customerName; }
    public void setCustomerName(String customerName) { this.customerName = customerName; }

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }

    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }

    public AccountType getAccountType() { return accountType; }
    public void setAccountType(AccountType accountType) { this.accountType = accountType; }

    public BigDecimal getBalance() { return balance; }
    public void setBalance(BigDecimal balance) { this.balance = balance; }

    public AccountStatus getStatus() { return status; }
    public void setStatus(AccountStatus status) { this.status = status; }

    public Instant getCreatedAt() { return createdAt; }
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }
}
