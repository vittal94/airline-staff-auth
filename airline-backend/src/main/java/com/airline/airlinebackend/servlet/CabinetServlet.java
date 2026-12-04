package com.airline.airlinebackend.servlet;

import com.airline.airlinebackend.dto.request.UpdateCabinetRequest;
import com.airline.airlinebackend.dto.response.ApiResponse;
import com.airline.airlinebackend.dto.response.CabinetResponse;
import com.airline.airlinebackend.model.User;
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

/**
 * User cabinet (profile) servlet
 */
@WebServlet(name = "CabinetServlet", urlPatterns = {"/api/cabinet"})
public class CabinetServlet extends HttpServlet {
    private static final Logger logger = LoggerFactory.getLogger(CabinetServlet.class);

    private UserService userService;

    public CabinetServlet() {}

    //For test only
    public CabinetServlet(UserService userService) {
        this.userService = userService;
    }

    @Override
    public void init() throws ServletException {
        userService = new UserService();
    }

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        try {
            User currentUser = getCurrentUser(req, resp);

            if (currentUser == null) return;

            //Refresh user data from database
            User user = userService.getById(currentUser.getId());

            ServletUtil.writeSuccess(resp, CabinetResponse.fromUser(user));
        } catch (Exception e) {
            ServletUtil.writeError(resp, req, e);
        }
    }

    @Override
    protected void doPut(HttpServletRequest req, HttpServletResponse resp) throws ServletException, IOException {
        try {
            User currentUser = getCurrentUser(req,resp);
            if (currentUser == null) return;

            UpdateCabinetRequest updateRequest = ServletUtil.readJsonBody(req, UpdateCabinetRequest.class);

            User updatedUser = userService.updateCabinet(currentUser.getId(), updateRequest);

            ServletUtil.writeSuccess(resp, CabinetResponse.fromUser(updatedUser));
        } catch (Exception e) {
            ServletUtil.writeError(resp, req, e);
        }
    }

    private User getCurrentUser(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        User currentUser = (User) req.getAttribute("user");

        if (currentUser == null) {
            resp.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            ServletUtil.writeJsonResponse(resp, 401, ApiResponse.error("Not authenticated"));
            return null;
        }
        return currentUser;
    }
}
