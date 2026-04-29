package com.demo.inventoryservice.service;

import com.demo.inventoryservice.model.InventoryItem;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class InventoryService {

    private static final Logger log = LoggerFactory.getLogger(InventoryService.class);

    private static final Map<String, InventoryItem> INVENTORY = Arrays.asList(
        new InventoryItem("ITEM-A", "Laptop Pro 15",   120, "WH-NORTH"),
        new InventoryItem("ITEM-B", "Wireless Mouse",  450, "WH-SOUTH"),
        new InventoryItem("ITEM-C", "USB-C Hub 7-in-1",300, "WH-EAST"),
        new InventoryItem("ITEM-D", "Mechanical Keyboard", 75, "WH-WEST")
    ).stream().collect(Collectors.toMap(InventoryItem::getItemCode, Function.identity()));

    public List<InventoryItem> getAllItems() {
        log.info("Fetching all inventory items");
        return List.copyOf(INVENTORY.values());
    }

    public InventoryItem getItemByCode(String code) {
        log.info("Fetching inventory item code={}", code);
        return INVENTORY.getOrDefault(code,
            new InventoryItem(code, "Unknown", 0, "N/A"));
    }
}
