package com.airline.airlinebackend.servlet;

import com.airline.airlinebackend.dto.request.ChangePasswordRequest;
import com.airline.airlinebackend.dto.request.LoginRequest;
import com.airline.airlinebackend.dto.request.RegisterRequest;
import com.airline.airlinebackend.dto.request.ResendConfirmationRequest;
import com.airline.airlinebackend.dto.response.ApiResponse;
import com.airline.airlinebackend.dto.response.UserResponse;
import com.airline.airlinebackend.model.User;
import com.airline.airlinebackend.security.CsrfTokenService;
import com.airline.airlinebackend.security.PostgresSessionStore;
import com.airline.airlinebackend.service.AuthService;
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
import java.util.Map;

/**
 * Authentication servlet handling login, logout, registration
 */
@WebServlet(name = "AuthServlet", urlPatterns = {"/api/auth/*"})
public class AuthServlet extends HttpServlet {
    private static final Logger logger = LoggerFactory.getLogger(AuthServlet.class);

    private AuthService authService;
    private UserService userService;
    private PostgresSessionStore sessionStore;
    private CsrfTokenService csrfTokenService;

    @Override
    public void init() {
        this.authService = new AuthService();
        this.userService = new UserService();
        this.sessionStore = new PostgresSessionStore();
        this.csrfTokenService = new CsrfTokenService();
    }

    public AuthServlet() {}

    public AuthServlet(
            AuthService authService,
            UserService userService,
            PostgresSessionStore sessionStore,
            CsrfTokenService csrfTokenService
    ) {
        this.authService = authService;
        this.userService = userService;
        this.sessionStore = sessionStore;
        this.csrfTokenService = csrfTokenService;
    }

    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        String action = getAction(req);

        try {
        switch (action) {
            case "login" -> handleLogin(req,resp);
            case "logout" -> handleLogout(req,resp);
            case "register" -> handleRegister(req,resp);
            case "change-password" -> handleChangePassword(req,resp);
            case "resend-confirmation" -> handleResendConfirmation(req,resp);
            default -> {
                resp.setStatus(HttpServletResponse.SC_NOT_FOUND);
                ServletUtil.writeJsonResponse(resp, 404,
                        ApiResponse.error("Endpoint not found"));
            }
        }
        } catch (Exception e) {
            ServletUtil.writeError(resp, req, e);
        }

    }

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        String action = getAction(req);

        try {
            switch (action) {
                case "confirm-email" -> handleConfirmEmail(req,resp);
                case "me" -> handleGetCurrentUser(req,resp);
                case "csrf-token" -> handleGetCsrfToken(resp);
                default -> {
                    resp.setStatus(HttpServletResponse.SC_NOT_FOUND);
                    ServletUtil.writeJsonResponse(resp, 404,
                            ApiResponse.error("Endpoint not found"));
                }

            }
        } catch (Exception e) {
            ServletUtil.writeError(resp, req, e);
        }

    }

    private void handleLogin(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        LoginRequest loginRequest = ServletUtil.readJsonBody(req, LoginRequest.class);

        User user = authService.login(loginRequest, req, resp, sessionStore);

        //Create new CSRF token after login
        csrfTokenService.generateToken(resp);

        ServletUtil.writeSuccess(resp, UserResponse.fromUser(user));
    }

    private void handleRegister(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        RegisterRequest registerRequest = ServletUtil.readJsonBody(req, RegisterRequest.class);

        User user = userService.register(registerRequest);

        ServletUtil.writeCreated(resp, ApiResponse.success(
                "Registration successful, pleas check your email to confirm your account",
                UserResponse.fromUser(user)
        ));
    }

    private void handleLogout(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        authService.logout(req, resp, sessionStore);

        csrfTokenService.clearToken(resp);

        ServletUtil.writeSuccess(resp, ApiResponse.success("Logout successful"));
    }

    private void handleChangePassword(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        User currentUser = (User) req.getAttribute("user");

        if (currentUser == null) {
            resp.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            ServletUtil.writeJsonResponse(resp, 401,
                    ApiResponse.error("Not authenticated"));
            return;
        }
        ChangePasswordRequest changePasswordRequest = ServletUtil.readJsonBody(req, ChangePasswordRequest.class);

        authService.changePassword(
                currentUser.getId(),
                changePasswordRequest.getOldPassword(),
                changePasswordRequest.getNewPassword(),
                req, resp, sessionStore
        );
        ServletUtil.writeSuccess(resp, "Password changed successful");
    }

    private void handleConfirmEmail(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        String token = req.getParameter("token");

        if(token == null || token.isBlank()) {
            resp.setStatus(HttpServletResponse.SC_BAD_REQUEST);
            ServletUtil.writeJsonResponse(resp, 400,
                    ApiResponse.error("Token is required"));
            return;
        }
        userService.confirmEmail(token);

        ServletUtil.writeSuccess(resp,
                "Email confirmation successful. Your account is now pending admin approval");
    }

    private void handleResendConfirmation(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        ResendConfirmationRequest confirmationReq = ServletUtil.readJsonBody(req, ResendConfirmationRequest.class);

        userService.resendConfirmationEmail(confirmationReq.getEmail());

        //Always return success to prevent email enumeration
        ServletUtil.writeSuccess(resp,
                "If the email exists and is pending confirmation, a new confirmation email has been sent.");
    }

    private void handleGetCurrentUser(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        User currentUser = (User) req.getAttribute("user");

        if (currentUser == null) {
            resp.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            ServletUtil.writeJsonResponse(resp, 401, ApiResponse.error("Not authenticated"));
            return;
        }
        ServletUtil.writeSuccess(resp, UserResponse.fromUser(currentUser));
    }

    private void handleGetCsrfToken(HttpServletResponse resp) throws IOException {
        String token = csrfTokenService.generateToken(resp);
        ServletUtil.writeSuccess(resp, Map.of("csrfToken", token));
    }

    private String getAction(HttpServletRequest req) {
        String pathInfo = req.getPathInfo();

        if (pathInfo == null || pathInfo.equals("/")) {
            return "";
        }
        return pathInfo.substring(1); //Remove leading slash
    }
}
