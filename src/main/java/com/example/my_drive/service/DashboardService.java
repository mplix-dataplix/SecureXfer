package com.example.my_drive.service;

import com.example.my_drive.dao.FileDAO;
import com.example.my_drive.dao.ShareDAO;
import com.example.my_drive.model.DashboardStats;
import org.springframework.stereotype.Service;

@Service
public class DashboardService {

    private final FileDAO fileDAO;
    private final ShareDAO shareDAO;

    public DashboardService(FileDAO fileDAO, ShareDAO shareDAO) {
        this.fileDAO = fileDAO;
        this.shareDAO = shareDAO;
    }

    public DashboardStats statsFor(String userId) {
        return new DashboardStats(
                fileDAO.count(userId, null),
                fileDAO.count(userId, "UPLOADED"),
                shareDAO.countByStatus(userId, "QUEUED"),
                shareDAO.countByStatus(userId, "SHARED"));
    }
}