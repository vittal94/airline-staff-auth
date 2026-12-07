package com.airline.airlinebackend.servlet;

import com.airline.airlinebackend.dto.response.ApiResponse;
import com.airline.airlinebackend.dto.response.UserResponse;
import com.airline.airlinebackend.exception.ValidationException;
import com.airline.airlinebackend.model.User;
import com.airline.airlinebackend.model.enums.Role;
import com.airline.airlinebackend.model.enums.UserStatus;
import com.airline.airlinebackend.service.UserService;
import com.airline.airlinebackend.util.ServletUtil;
import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

/**
 * Admin servlet for user management
 */
@WebServlet(name = "AdminServlet", urlPatterns = {"/api/admin/*"})
public class AdminServlet extends HttpServlet {
    private static final Logger logger = LoggerFactory.getLogger(AdminServlet.class);

    private UserService userService;

    public AdminServlet() {}

    public AdminServlet(UserService userService) {
        this.userService = userService;
    }

    @Override
    public void init() throws ServletException {
        this.userService = new UserService();
    }

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        try {
            User currentUser = getCurrentAdmin(request, response);
            if (currentUser == null) return;

            String path = request.getPathInfo();

            if (path == null || path.equals("/") || path.equals("/users")) {
                handleGetUsers(request, response);
            } else if (path.startsWith("/users/")) {
                String userId = path.substring("/users/".length());
                handleGetUser(userId, response);
            } else {
                response.setStatus(HttpServletResponse.SC_NOT_FOUND);
                ServletUtil.writeJsonResponse(response, 404, ApiResponse.error("Endpoint not found"));
            }
        } catch (Exception e) {
            ServletUtil.writeError(response, request, e);
        }
    }

    @Override
    protected void doPut(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        try {
            User currentUser = getCurrentAdmin(request, response);
            if (currentUser == null) return;

            String path = request.getPathInfo();

            if (path != null && path.contains("/users/") && path.contains("/approve")) {
                String userId = extractUserId(path);
                handleApproveUser(userId, currentUser, response);
            } else if (path != null && path.contains("/users/") && path.contains("/block")) {
                String userId = extractUserId(path);
                handleBlockUser(userId, currentUser, response);
            } else if (path != null && path.contains("/users/") && path.contains("/unblock")) {
                String userId = extractUserId(path);
                handleUnblockUser(userId, currentUser, response);
            } else {
                response.setStatus(HttpServletResponse.SC_NOT_FOUND);
                ServletUtil.writeJsonResponse(response, 404, ApiResponse.error("Endpoint not found"));
            }
        } catch (Exception e) {
            ServletUtil.writeError(response, request, e);
        }
    }

    @Override
    protected void doDelete(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        try {
            User currentUser = getCurrentAdmin(request, response);
            if (currentUser == null) return;

            String path = request.getPathInfo();

            if (path != null && path.startsWith("/users/")) {
                String userId = path.substring("/users/".length());
                // Remove any trailing path segments
                if (userId.contains("/")) {
                    userId = userId.substring(0, userId.indexOf("/"));
                }
                handleDeleteUser(userId, currentUser, response);
            } else {
                response.setStatus(HttpServletResponse.SC_NOT_FOUND);
                ServletUtil.writeJsonResponse(response, 404, ApiResponse.error("Endpoint not found"));
            }
        } catch (Exception e) {
            ServletUtil.writeError(response, request, e);
        }
    }

    private void handleGetUsers(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        String statusParam = request.getParameter("status");

        List<User> users;
        if (statusParam != null && !statusParam.isEmpty()) {
            try {
                UserStatus status = UserStatus.fromValue(statusParam);
                users = userService.getUsersByStatus(status);
            } catch (IllegalArgumentException e) {
                throw new ValidationException("Invalid status: " + statusParam);
            }
        } else {
            users = userService.getAllUsers();
        }

        List<UserResponse> userResponses = users.stream()
                .map(UserResponse::fromUser)
                .toList();

        ServletUtil.writeSuccess(response, userResponses);
    }

    private void handleGetUser(String userId, HttpServletResponse response)
            throws IOException {
        UUID id = parseUUID(userId);
        User user = userService.getById(id);
        ServletUtil.writeSuccess(response, UserResponse.fromUser(user));
    }

    private void handleApproveUser(String userId, User admin, HttpServletResponse response)
            throws IOException {
        UUID id = parseUUID(userId);
        userService.approveUser(id, admin.getId());

        User user = userService.getById(id);
        ServletUtil.writeSuccess(response, ApiResponse.success(
                "User approved successfully", UserResponse.fromUser(user)));
    }

    private void handleBlockUser(String userId, User admin, HttpServletResponse response)
            throws IOException {
        UUID id = parseUUID(userId);
        userService.blockUser(id, admin.getId());

        User user = userService.getById(id);
        ServletUtil.writeSuccess(response, ApiResponse.success(
                "User blocked successfully", UserResponse.fromUser(user)));
    }

    private void handleUnblockUser(String userId, User admin, HttpServletResponse response)
            throws IOException {
        UUID id = parseUUID(userId);
        userService.unblockUser(id, admin.getId());

        User user = userService.getById(id);
        ServletUtil.writeSuccess(response, ApiResponse.success(
                "User unblocked successfully", UserResponse.fromUser(user)));
    }

    private void handleDeleteUser(String userId, User admin, HttpServletResponse response)
            throws IOException {
        UUID id = parseUUID(userId);
        userService.deleteUser(id, admin.getId());

        ServletUtil.writeSuccess(response, "User deleted successfully");
    }

    private User getCurrentAdmin(HttpServletRequest request, HttpServletResponse response)
            throws IOException {
        User currentUser = (User) request.getAttribute("user");

        if (currentUser == null) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            ServletUtil.writeJsonResponse(response, 401, ApiResponse.error("Not authenticated"));
            return null;
        }

        if (currentUser.getRole() != Role.ADMIN) {
            response.setStatus(HttpServletResponse.SC_FORBIDDEN);
            ServletUtil.writeJsonResponse(response, 403,
                    ApiResponse.error("Admin access required"));
            return null;
        }

        return currentUser;
    }

    private UUID parseUUID(String userId) {
        try {
            return UUID.fromString(userId);
        } catch (IllegalArgumentException e) {
            throw new ValidationException("Invalid user ID format");
        }
    }

    private String extractUserId(String path) {
        // Pattern: /users/{id}/action
        String[] parts = path.split("/");
        for (int i = 0; i < parts.length; i++) {
            if ("users".equals(parts[i]) && i + 1 < parts.length) {
                return parts[i + 1];
            }
        }
        throw new ValidationException("User ID not found in path");
    }
}
