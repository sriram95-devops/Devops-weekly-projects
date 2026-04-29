package com.bank.transaction.controller;

import com.bank.transaction.model.Transaction;
import com.bank.transaction.service.TransactionService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/transactions")
public class TransactionController {

    private final TransactionService transactionService;

    public TransactionController(TransactionService transactionService) {
        this.transactionService = transactionService;
    }

    @GetMapping
    public List<Transaction> getAll() {
        return transactionService.getAll();
    }

    @GetMapping("/{txnId}")
    public Transaction getById(@PathVariable String txnId) {
        return transactionService.getById(txnId);
    }

    @GetMapping("/account/{accountNumber}")
    public List<Transaction> getByAccount(@PathVariable String accountNumber) {
        return transactionService.getByAccount(accountNumber);
    }

    /**
     * Process a transfer between two accounts.
     * This triggers the full 2-hop trace: transaction-service → account-service
     */
    @PostMapping("/transfer")
    @ResponseStatus(HttpStatus.CREATED)
    public Transaction transfer(@RequestBody TransferRequest request) {
        return transactionService.processTransfer(
            request.fromAccount(), request.toAccount(),
            request.amount(), request.description()
        );
    }

    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of("status", "UP", "service", "transaction-service");
    }

    public record TransferRequest(
        String fromAccount,
        String toAccount,
        BigDecimal amount,
        String description
    ) {}
}
