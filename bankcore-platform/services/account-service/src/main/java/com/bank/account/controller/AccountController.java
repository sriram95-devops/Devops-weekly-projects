package com.bank.account.controller;

import com.bank.account.model.Account;
import com.bank.account.service.AccountService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/accounts")
public class AccountController {

    private final AccountService accountService;

    public AccountController(AccountService accountService) {
        this.accountService = accountService;
    }

    @GetMapping
    public List<Account> getAllAccounts() {
        return accountService.getAllAccounts();
    }

    @GetMapping("/{accountNumber}")
    public Account getAccount(@PathVariable String accountNumber) {
        return accountService.getAccount(accountNumber);
    }

    @GetMapping("/{accountNumber}/balance")
    public Map<String, Object> getBalance(@PathVariable String accountNumber) {
        BigDecimal balance = accountService.getBalance(accountNumber);
        return Map.of(
            "accountNumber", accountNumber,
            "balance", balance,
            "currency", "USD"
        );
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Account createAccount(@RequestBody CreateAccountRequest request) {
        return accountService.createAccount(
            request.customerName(), request.email(), request.phone(),
            request.accountType(), request.initialDeposit()
        );
    }

    @PostMapping("/{accountNumber}/deposit")
    public Account deposit(@PathVariable String accountNumber,
                           @RequestBody AmountRequest request) {
        return accountService.deposit(accountNumber, request.amount());
    }

    @PostMapping("/{accountNumber}/withdraw")
    public Account withdraw(@PathVariable String accountNumber,
                            @RequestBody AmountRequest request) {
        return accountService.withdraw(accountNumber, request.amount());
    }

    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of("status", "UP", "service", "account-service");
    }

    // ── Request records ───────────────────────────────────────────────────────

    public record CreateAccountRequest(
        String customerName,
        String email,
        String phone,
        Account.AccountType accountType,
        BigDecimal initialDeposit
    ) {}

    public record AmountRequest(BigDecimal amount) {}
}
