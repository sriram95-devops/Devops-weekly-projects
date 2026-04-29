package com.demo.userservice.controller;

import com.demo.userservice.model.User;
import com.demo.userservice.service.UserService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/users")
public class UserController {

    @Autowired
    private UserService userService;

    @GetMapping
    public List<User> getAllUsers() {
        return userService.getAllUsers();
    }

    @GetMapping("/{id}/orders")
    public Map<String, Object> getUserWithOrders(@PathVariable Long id) {
        return userService.getUserWithOrders(id);
    }

    @GetMapping("/health")
    public String health() {
        return "User Service OK";
    }
}
