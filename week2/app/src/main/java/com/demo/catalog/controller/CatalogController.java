package com.demo.catalog.controller;

import com.demo.catalog.model.Product;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/catalog")
public class CatalogController {

    @Value("${spring.profiles.active:default}")
    private String activeProfile;

    @GetMapping
    public List<Product> getProducts() {
        return Arrays.asList(
            new Product(1L, "Laptop Pro 15",    "Electronics", 1299.99),
            new Product(2L, "Wireless Mouse",   "Accessories", 29.99),
            new Product(3L, "USB-C Hub",        "Accessories", 49.99),
            new Product(4L, "Mechanical Keyboard", "Electronics", 89.99)
        );
    }

    @GetMapping("/env")
    public Map<String, String> env() {
        return Map.of(
            "environment", activeProfile,
            "version", System.getenv().getOrDefault("APP_VERSION", "local")
        );
    }

    @GetMapping("/health")
    public String health() {
        return "Catalog Service OK - env: " + activeProfile;
    }
}
