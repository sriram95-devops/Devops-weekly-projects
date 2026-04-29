package com.demo.inventoryservice.controller;

import com.demo.inventoryservice.model.InventoryItem;
import com.demo.inventoryservice.service.InventoryService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/inventory")
public class InventoryController {

    @Autowired
    private InventoryService inventoryService;

    @GetMapping
    public List<InventoryItem> getAllItems() {
        return inventoryService.getAllItems();
    }

    @GetMapping("/{code}")
    public InventoryItem getItem(@PathVariable String code) {
        return inventoryService.getItemByCode(code);
    }

    @GetMapping("/health")
    public String health() {
        return "Inventory Service OK";
    }
}
