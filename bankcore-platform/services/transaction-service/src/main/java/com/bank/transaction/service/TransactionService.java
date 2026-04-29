package com.bank.transaction.service;

import com.bank.transaction.model.Transaction;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

@Service
public class TransactionService {

    private static final Logger log = LoggerFactory.getLogger(TransactionService.class);

    private final RestTemplate restTemplate;
    private final String accountServiceUrl;
    private final Map<String, Transaction> store = new ConcurrentHashMap<>();

    private final Counter txnCompletedCounter;
    private final Counter txnFailedCounter;
    private final Counter transferCounter;

    public TransactionService(RestTemplate restTemplate,
                               MeterRegistry registry,
                               @Value("${account.service.url:http://account-service:8080}") String accountServiceUrl) {
        this.restTemplate = restTemplate;
        this.accountServiceUrl = accountServiceUrl;

        this.txnCompletedCounter = Counter.builder("bankcore_transaction_total")
                .tag("status", "COMPLETED")
                .description("Completed transactions")
                .register(registry);
        this.txnFailedCounter = Counter.builder("bankcore_transaction_total")
                .tag("status", "FAILED")
                .description("Failed transactions")
                .register(registry);
        this.transferCounter = Counter.builder("bankcore_transfer_total")
                .description("Total inter-account transfers")
                .register(registry);

        seedDemoTransactions();
    }

    private void seedDemoTransactions() {
        Transaction t1 = new Transaction(
            "TXN-SEED-001", "BK-00000001", null,
            new BigDecimal("1000.00"), Transaction.TransactionType.CREDIT, "Initial deposit");
        t1.setStatus(Transaction.TransactionStatus.COMPLETED);
        Transaction t2 = new Transaction(
            "TXN-SEED-002", "BK-00000001", "BK-00000002",
            new BigDecimal("200.00"), Transaction.TransactionType.TRANSFER, "Demo transfer");
        t2.setStatus(Transaction.TransactionStatus.COMPLETED);
        store.put(t1.getTransactionId(), t1);
        store.put(t2.getTransactionId(), t2);
    }

    public List<Transaction> getAll() {
        return new ArrayList<>(store.values());
    }

    public Transaction getById(String txnId) {
        Transaction txn = store.get(txnId);
        if (txn == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Transaction not found: " + txnId);
        }
        return txn;
    }

    public List<Transaction> getByAccount(String accountNumber) {
        return store.values().stream()
                .filter(t -> accountNumber.equals(t.getFromAccount()) || accountNumber.equals(t.getToAccount()))
                .collect(Collectors.toList());
    }

    /**
     * Process a TRANSFER: debit fromAccount, credit toAccount.
     * The account-service is called to validate both accounts exist and
     * that the source account has sufficient funds before any mutation.
     *
     * This is the core banking trace: transaction-service → account-service (2 hops)
     */
    public Transaction processTransfer(String fromAccount, String toAccount,
                                        BigDecimal amount, String description) {
        String txnId = "TXN-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        Transaction txn = new Transaction(txnId, fromAccount, toAccount, amount,
                                           Transaction.TransactionType.TRANSFER, description);
        store.put(txnId, txn);
        log.info("Processing transfer txnId={} from={} to={} amount={}", txnId, fromAccount, toAccount, amount);

        try {
            // Step 1: Verify both accounts exist (calls account-service)
            verifyAccount(fromAccount);
            verifyAccount(toAccount);

            // Step 2: Debit source account (calls account-service)
            withdraw(fromAccount, amount);

            // Step 3: Credit destination account (calls account-service)
            deposit(toAccount, amount);

            txn.setStatus(Transaction.TransactionStatus.COMPLETED);
            txnCompletedCounter.increment();
            transferCounter.increment();
            log.info("Transfer completed txnId={}", txnId);

        } catch (HttpClientErrorException e) {
            txn.setStatus(Transaction.TransactionStatus.FAILED);
            txn.setFailureReason(e.getResponseBodyAsString());
            txnFailedCounter.increment();
            log.error("Transfer failed txnId={} reason={}", txnId, e.getResponseBodyAsString());
        }

        return txn;
    }

    private void verifyAccount(String accountNumber) {
        restTemplate.getForObject(accountServiceUrl + "/api/accounts/" + accountNumber, Object.class);
    }

    private void deposit(String accountNumber, BigDecimal amount) {
        restTemplate.postForObject(
            accountServiceUrl + "/api/accounts/" + accountNumber + "/deposit",
            Map.of("amount", amount),
            Object.class
        );
    }

    private void withdraw(String accountNumber, BigDecimal amount) {
        restTemplate.postForObject(
            accountServiceUrl + "/api/accounts/" + accountNumber + "/withdraw",
            Map.of("amount", amount),
            Object.class
        );
    }
}
