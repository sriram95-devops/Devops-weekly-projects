package com.bank.account.service;

import com.bank.account.model.Account;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

@Service
public class AccountService {

    private static final Logger log = LoggerFactory.getLogger(AccountService.class);

    private final Map<String, Account> accounts = new ConcurrentHashMap<>();
    private final AtomicInteger accountCounter = new AtomicInteger(1);

    private final Counter depositCounter;
    private final Counter withdrawCounter;
    private final Counter balanceQueryCounter;
    private final Counter insufficientFundsCounter;

    public AccountService(MeterRegistry registry) {
        this.depositCounter = Counter.builder("bankcore_deposit_total")
                .description("Total number of deposits processed")
                .register(registry);
        this.withdrawCounter = Counter.builder("bankcore_withdrawal_total")
                .description("Total number of withdrawals processed")
                .register(registry);
        this.balanceQueryCounter = Counter.builder("bankcore_balance_query_total")
                .description("Total number of balance queries")
                .register(registry);
        this.insufficientFundsCounter = Counter.builder("bankcore_insufficient_funds_total")
                .description("Total number of rejections due to insufficient funds")
                .register(registry);

        // Seed two demo accounts for testing
        seedDemoAccounts();
    }

    private void seedDemoAccounts() {
        Account alice = new Account(
            "BK-00000001", "Alice Johnson", "alice@bankcore.com",
            "+1-555-0101", Account.AccountType.SAVINGS, new BigDecimal("5000.00"));
        Account bob = new Account(
            "BK-00000002", "Bob Smith", "bob@bankcore.com",
            "+1-555-0102", Account.AccountType.CURRENT, new BigDecimal("3200.00"));
        accounts.put(alice.getAccountNumber(), alice);
        accounts.put(bob.getAccountNumber(), bob);
        accountCounter.set(3);
    }

    public List<Account> getAllAccounts() {
        log.info("Listing all accounts, count={}", accounts.size());
        return new ArrayList<>(accounts.values());
    }

    public Account getAccount(String accountNumber) {
        Account account = accounts.get(accountNumber);
        if (account == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                "Account not found: " + accountNumber);
        }
        return account;
    }

    public BigDecimal getBalance(String accountNumber) {
        Account account = getAccount(accountNumber);
        balanceQueryCounter.increment();
        log.info("Balance query accountNumber={} balance={}", accountNumber, account.getBalance());
        return account.getBalance();
    }

    public Account createAccount(String customerName, String email, String phone,
                                  Account.AccountType type, BigDecimal initialDeposit) {
        String accountNumber = String.format("BK-%08d", accountCounter.getAndIncrement());
        Account account = new Account(accountNumber, customerName, email, phone, type, initialDeposit);
        accounts.put(accountNumber, account);
        log.info("Account created accountNumber={} customer={} type={} initialDeposit={}",
            accountNumber, customerName, type, initialDeposit);
        return account;
    }

    public synchronized Account deposit(String accountNumber, BigDecimal amount) {
        validateAmount(amount);
        Account account = getAccount(accountNumber);
        requireActive(account);
        account.setBalance(account.getBalance().add(amount));
        depositCounter.increment();
        log.info("Deposit processed accountNumber={} amount={} newBalance={}",
            accountNumber, amount, account.getBalance());
        return account;
    }

    public synchronized Account withdraw(String accountNumber, BigDecimal amount) {
        validateAmount(amount);
        Account account = getAccount(accountNumber);
        requireActive(account);
        if (account.getBalance().compareTo(amount) < 0) {
            insufficientFundsCounter.increment();
            log.warn("Insufficient funds accountNumber={} requested={} available={}",
                accountNumber, amount, account.getBalance());
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                "Insufficient funds. Available: " + account.getBalance());
        }
        account.setBalance(account.getBalance().subtract(amount));
        withdrawCounter.increment();
        log.info("Withdrawal processed accountNumber={} amount={} newBalance={}",
            accountNumber, amount, account.getBalance());
        return account;
    }

    private void validateAmount(BigDecimal amount) {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Amount must be positive");
        }
    }

    private void requireActive(Account account) {
        if (account.getStatus() != Account.AccountStatus.ACTIVE) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                "Account is " + account.getStatus() + ". Transactions are not allowed.");
        }
    }
}
