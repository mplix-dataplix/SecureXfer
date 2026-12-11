package com.example.my_drive.model;

public class DashboardStats {
    private final long total;
    private final long uploaded;
    private final long queued;
    private final long completed;

    public DashboardStats(long total, long uploaded, long queued, long completed) {
        this.total = total;
        this.uploaded = uploaded;
        this.queued = queued;
        this.completed = completed;
    }

    public long getTotal() { return total; }
    public long getUploaded() { return uploaded; }
    public long getQueued() { return queued; }
    public long getCompleted() { return completed; }
}