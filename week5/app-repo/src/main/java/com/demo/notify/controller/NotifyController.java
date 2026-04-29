package com.demo.notify.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/notify")
public class NotifyController {

    @Value("${spring.profiles.active:default}")
    private String env;

    @Value("${app.version:unknown}")
    private String version;

    @GetMapping("/ping")
    public Map<String, String> ping() {
        return Map.of(
            "status",      "ok",
            "service",     "notify-service",
            "environment", env,
            "version",     version
        );
    }

    @PostMapping("/send")
    public Map<String, String> send(@RequestBody Map<String, String> body) {
        String message = body.getOrDefault("message", "(empty)");
        return Map.of(
            "sent",        "true",
            "message",     message,
            "environment", env
        );
    }
}
