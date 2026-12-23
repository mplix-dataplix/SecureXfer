package com.example.my_drive.model;

/** One row of the product_info table. */
public record ProductInfo(String serviceTag, String customer, String customerAddress, String maker,
                          String model, String serialNumber, String softwareVersion) {
}