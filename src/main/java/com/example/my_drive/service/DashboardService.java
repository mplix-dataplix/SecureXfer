package com.example.my_drive.service;

import com.example.my_drive.dao.FileDAO;
import com.example.my_drive.dao.ShareDAO;
import com.example.my_drive.dao.UserDAO;
import com.example.my_drive.model.DashboardStats;
import com.example.my_drive.model.User;
import org.springframework.stereotype.Service;

@Service
public class DashboardService {

    private final FileDAO fileDAO;
    private final ShareDAO shareDAO;
    private final UserDAO userDAO;

    public DashboardService(FileDAO fileDAO, ShareDAO shareDAO, UserDAO userDAO) {
        this.fileDAO = fileDAO;
        this.shareDAO = shareDAO;
        this.userDAO = userDAO;
    }

    /** The files and shares tables identify people by username, so the id is looked up first. */
    public DashboardStats statsFor(String userId) {
        User user = userDAO.findById(userId);
        if (user == null) return new DashboardStats(0, 0, 0, 0);
        String username = user.getUsername();
        return new DashboardStats(
                fileDAO.count(username, null),
                fileDAO.count(username, "UPLOADED"),
                shareDAO.countByStatus(username, "QUEUED"),
                shareDAO.countByStatus(username, "SHARED"));
    }
}