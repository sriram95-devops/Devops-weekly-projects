package com.demo.orderservice.controller;

import com.demo.orderservice.model.Order;
import com.demo.orderservice.service.OrderService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/orders")
public class OrderController {

    @Autowired
    private OrderService orderService;

    @GetMapping
    public List<Order> getOrders(@RequestParam(required = false) Long userId) {
        return orderService.getOrdersByUserId(userId);
    }

    @GetMapping("/{id}/detail")
    public Map<String, Object> getOrderWithInventory(@PathVariable Long id) {
        return orderService.getOrderWithInventory(id);
    }

    @GetMapping("/health")
    public String health() {
        return "Order Service OK";
    }
}
