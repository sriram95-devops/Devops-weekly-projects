package com.demo.orderservice.service;

import com.demo.orderservice.model.Order;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    @Autowired
    private RestTemplate restTemplate;

    @Value("${inventory.service.url:http://inventory-service:8080}")
    private String inventoryServiceUrl;

    private static final List<Order> ORDERS = Arrays.asList(
        new Order(101L, 1L, "ITEM-A", 2, "CONFIRMED"),
        new Order(102L, 1L, "ITEM-B", 1, "SHIPPED"),
        new Order(103L, 2L, "ITEM-C", 3, "PENDING"),
        new Order(104L, 3L, "ITEM-A", 1, "DELIVERED")
    );

    public List<Order> getOrdersByUserId(Long userId) {
        log.info("Fetching orders for userId={}", userId);
        if (userId == null) return ORDERS;
        return ORDERS.stream()
            .filter(o -> o.getUserId().equals(userId))
            .collect(Collectors.toList());
    }

    public Map<String, Object> getOrderWithInventory(Long orderId) {
        log.info("Fetching order {} with inventory details", orderId);
        Order order = ORDERS.stream()
            .filter(o -> o.getId().equals(orderId))
            .findFirst()
            .orElse(new Order(orderId, 0L, "UNKNOWN", 0, "NOT_FOUND"));

        Object inventoryItem = restTemplate.getForObject(
            inventoryServiceUrl + "/api/inventory/" + order.getProduct(), Object.class
        );

        Map<String, Object> result = new HashMap<>();
        result.put("order", order);
        result.put("inventoryDetail", inventoryItem);
        return result;
    }
}
