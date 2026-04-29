package com.demo.userservice.service;

import com.demo.userservice.model.User;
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

@Service
public class UserService {

    private static final Logger log = LoggerFactory.getLogger(UserService.class);

    @Autowired
    private RestTemplate restTemplate;

    @Value("${order.service.url:http://order-service:8080}")
    private String orderServiceUrl;

    public List<User> getAllUsers() {
        log.info("Fetching all users");
        return Arrays.asList(
            new User(1L, "Alice Johnson", "alice@example.com"),
            new User(2L, "Bob Smith", "bob@example.com"),
            new User(3L, "Charlie Brown", "charlie@example.com")
        );
    }

    public Map<String, Object> getUserWithOrders(Long id) {
        log.info("Fetching user {} with orders", id);
        User user = new User(id, "User-" + id, "user" + id + "@example.com");
        Object orders = restTemplate.getForObject(
            orderServiceUrl + "/api/orders?userId=" + id, Object.class
        );
        Map<String, Object> result = new HashMap<>();
        result.put("user", user);
        result.put("orders", orders);
        return result;
    }
}
