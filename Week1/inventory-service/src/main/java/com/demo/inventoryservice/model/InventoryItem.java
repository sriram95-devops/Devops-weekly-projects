package com.demo.inventoryservice.model;

public class InventoryItem {
    private String itemCode;
    private String name;
    private Integer stock;
    private String warehouse;

    public InventoryItem() {}

    public InventoryItem(String itemCode, String name, Integer stock, String warehouse) {
        this.itemCode = itemCode;
        this.name = name;
        this.stock = stock;
        this.warehouse = warehouse;
    }

    public String getItemCode() { return itemCode; }
    public void setItemCode(String itemCode) { this.itemCode = itemCode; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public Integer getStock() { return stock; }
    public void setStock(Integer stock) { this.stock = stock; }

    public String getWarehouse() { return warehouse; }
    public void setWarehouse(String warehouse) { this.warehouse = warehouse; }
}
