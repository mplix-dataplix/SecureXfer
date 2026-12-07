package com.example.my_drive.model;

import java.util.List;

public class HistoryPage<T> {
    public static final List<Integer> SIZES = List.of(5, 10, 15);
    public static final int DEFAULT_SIZE = 5;

    private final List<T> items;
    private final int page;
    private final int size;
    private final int totalItems;
    private final int totalPages;

    public HistoryPage(List<T> items, int page, int size, int totalItems, int totalPages) {
        this.items = items;
        this.page = page;
        this.size = size;
        this.totalItems = totalItems;
        this.totalPages = totalPages;
    }

    public List<T> getItems() { return items; }
    public int getPage() { return page; }
    public int getSize() { return size; }
    public int getTotalItems() { return totalItems; }
    public int getTotalPages() { return totalPages; }
    public boolean isHasPrev() { return page > 1; }
    public boolean isHasNext() { return page < totalPages; }
    public int getFrom() { return totalItems == 0 ? 0 : (page - 1) * size + 1; }
    public int getTo() { return Math.min(page * size, totalItems); }
}