package com.airline.airlinebackend.servlet;

import com.airline.airlinebackend.dto.response.ApiResponse;
import com.airline.airlinebackend.dto.response.DashboardResponse;
import com.airline.airlinebackend.dto.response.UserResponse;
import com.airline.airlinebackend.model.User;
import com.airline.airlinebackend.service.UserService;
import com.airline.airlinebackend.util.ServletUtil;
import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Dashboard servlet for different roles
 */
@WebServlet(name = "DashboardServlet", urlPatterns = {"/api/dashboard/*"})
public class DashboardServlet extends HomeServlet {
    private static final Logger logger = LoggerFactory.getLogger(DashboardServlet.class);

    private UserService userService;

    @Override
    public void init() throws ServletException {
        this.userService = new UserService();
    }

    public DashboardServlet() {}

    public DashboardServlet(UserService userService) {
        this.userService = userService;
    }

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws ServletException, IOException {
        try {
            User currentUser = getCurrentUser(req,resp);
            if (currentUser == null) return;

            String dashboardType = getDashboardType(req);

            switch (dashboardType) {
                case "admin" -> handleAdminDashboard(currentUser, resp);
                case "flight-manager" -> handleFlightManagerDashboard(currentUser, resp);
                case "customer-manager" -> handleCustomerManager(currentUser,resp);
                default -> {
                    resp.setStatus(HttpServletResponse.SC_NOT_FOUND);
                    ServletUtil.writeJsonResponse(resp, 404,
                            ApiResponse.error("Dashboard not found"));
                }
            }
        } catch (Exception e) {
            ServletUtil.writeError(resp, req, e);
        }
    }

    private void handleAdminDashboard(User currentUser, HttpServletResponse resp) throws IOException {
        DashboardResponse dashboard = new DashboardResponse(
                currentUser.getName(),
                currentUser.getRole().getValue(),
                "ADMIN"
        );

        //Get all users for admin
        List<UserResponse> users = userService.getAllUsers().stream()
                .map(UserResponse::fromUser)
                .toList();
        dashboard.setUsers(users);

        //Get stats
        UserService.DashboardStats serviceStats = userService.getDashboardStats();
        DashboardResponse.DashboardStats stats = new DashboardResponse.DashboardStats();
        stats.setTotalUsers(serviceStats.totalUsers);
        stats.setActiveUsers(serviceStats.activeUsers);
        stats.setBlockedUsers(serviceStats.blockedUsers);
        stats.setPendingApproval(serviceStats.pendingApproval);
        dashboard.setStats(stats);

        ServletUtil.writeSuccess(resp, dashboard);
    }

    private void handleFlightManagerDashboard(User currentUser, HttpServletResponse resp) throws IOException {
        DashboardResponse dashboard = new DashboardResponse(
                currentUser.getName(),
                currentUser.getRole().getValue(),
                "FLIGHT_MANAGER"
        );

        //Flight manager specific data will be added here later

        ServletUtil.writeSuccess(resp, dashboard);
    }

    private void handleCustomerManager(User currentUser, HttpServletResponse resp) throws IOException {
        DashboardResponse dashboard = new DashboardResponse(
                currentUser.getName(),
                currentUser.getRole().getValue(),
                "CUSTOMER-MANAGER"
        );

        //Customer manager specific data will be added here later

        ServletUtil.writeSuccess(resp, dashboard);
    }

    private User getCurrentUser(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        User user = (User) req.getAttribute("user");

        if (user == null) {
            ServletUtil.writeJsonResponse(resp, 401,
                    ApiResponse.error("Not authenticated"));
            return null;
        }
        return user;
    }

    private String getDashboardType(HttpServletRequest req) {
        String path = req.getPathInfo();

        if (path == null || path.equals("/")) {
            return "";
        }
        return path.substring(1); //remove leading slash
    }
}
