package unittests.servlet;

import com.airline.airlinebackend.model.User;
import com.airline.airlinebackend.model.enums.Role;
import com.airline.airlinebackend.model.enums.UserStatus;
import com.airline.airlinebackend.service.UserService;
import com.airline.airlinebackend.servlet.AdminServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Captor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;
import java.io.PrintWriter;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Unit tests for {@link AdminServlet}.
 *
 * The servlet serves /api/admin/* and manages users: listing (optionally by
 * status), fetching by id, approving, blocking, unblocking, and deleting. Every
 * request must carry the "user" request attribute (set by the security filter)
 * with the ADMIN role; anything else is rejected with 401/403 before any
 * service interaction. These tests mock the collaborators and drive everything
 * through {@code service()}, verifying status codes, JSON bodies, and the
 * {@link UserService} interactions per endpoint.
 */
@DisplayName("AdminServlet")
@ExtendWith(MockitoExtension.class)
class AdminServletTest {

    @Mock
    private HttpServletRequest request;

    @Mock
    private HttpServletResponse response;

    @Mock
    private PrintWriter writer;

    @Mock
    private UserService userService;

    @InjectMocks
    private AdminServlet adminServlet;

    @Captor
    private ArgumentCaptor<String> bodyCaptor;

    private static final UUID ADMIN_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID USER_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");

    private User adminUser;
    private User managedUser;

    @BeforeEach
    void setUp() {
        adminUser = User.builder()
                .id(ADMIN_ID)
                .name("Alice Admin")
                .email("admin@airline.com")
                .passwordHash("$argon2id$encoded$hash")
                .role(Role.ADMIN)
                .status(UserStatus.ACTIVE)
                .build();

        managedUser = User.builder()
                .id(USER_ID)
                .name("Bob Customer")
                .email("bob@airline.com")
                .passwordHash("$argon2id$encoded$hash")
                .role(Role.CUSTOMER_MANAGER)
                .status(UserStatus.ACTIVE)
                .build();
    }

    // -- helpers ------------------------------------------------------------

    // doGET/doPut/doDelete have protected access; service() is the public
    // container entry point and dispatches by HTTP method.
    private void doMethod(String method) throws Exception {
        given(request.getMethod()).willReturn(method);
        adminServlet.service(request, response);
    }

    private void givenPath(String pathInfo) {
        given(request.getPathInfo()).willReturn(pathInfo);
    }

    private void givenAuthenticatedAdmin() {
        given(request.getAttribute("user")).willReturn(adminUser);
    }

    private void givenWriter() throws IOException {
        given(response.getWriter()).willReturn(writer);
    }

    private String writtenBody() throws IOException {
        then(writer).should().write(bodyCaptor.capture());
        return bodyCaptor.getValue();
    }

    // -- GET /api/admin/users --------------------------------------------------

    @Nested
    @DisplayName("GET /api/admin/users")
    class GetUsersTests {

        @Test
        @DisplayName("should respond 200 with all users when no status filter is given")
        void getAllUsers_noStatusParam_writesUserList() throws Exception {
            // Arrange
            givenAuthenticatedAdmin();
            givenPath(null);
            given(userService.getAllUsers()).willReturn(List.of(adminUser, managedUser));
            givenWriter();

            // Act
            doMethod("GET");

            // Assert
            then(response).should().setStatus(HttpServletResponse.SC_OK);
            assertThat(writtenBody())
                    .contains("\"success\":true")
                    .contains("\"email\":\"admin@airline.com\"")
                    .contains("\"email\":\"bob@airline.com\"")
                    .doesNotContain("passwordHash")
                    .doesNotContain("$argon2id$encoded$hash");

            then(userService).should().getAllUsers();
            then(userService).shouldHaveNoMoreInteractions();
        }

        @Test
        @DisplayName("should respond 200 with the filtered list when a valid status is given")
        void getUsersByStatus_validParam_queriesByStatus() throws Exception {
            // Arrange
            givenAuthenticatedAdmin();
            givenPath("/users");
            given(request.getParameter("status")).willReturn("BLOCKED");
            given(userService.getUsersByStatus(UserStatus.BLOCKED))
                    .willReturn(List.of(managedUser));
            givenWriter();

            // Act
            doMethod("GET");

            // Assert
            then(response).should().setStatus(HttpServletResponse.SC_OK);
            assertThat(writtenBody())
                    .contains("\"success\":true")
                    .contains("\"email\":\"bob@airline.com\"")
                    .doesNotContain("\"email\":\"admin@airline.com\"");

            then(userService).should().getUsersByStatus(UserStatus.BLOCKED);
            then(userService).shouldHaveNoMoreInteractions();
        }

        @Test
        @DisplayName("should respond 400 when the status filter is not a known status")
        void getUsersByStatus_invalidParam_writes400() throws Exception {
            // Arrange
            givenAuthenticatedAdmin();
            givenPath("/users");
            given(request.getParameter("status")).willReturn("NOT_A_STATUS");
            given(request.getRequestURI()).willReturn("/api/admin/users");
            givenWriter();

            // Act
            doMethod("GET");

            // Assert
            then(response).should().setStatus(HttpServletResponse.SC_BAD_REQUEST);
            assertThat(writtenBody())
                    .contains("\"success\":false")
                    .contains("Invalid status: NOT_A_STATUS");

            verifyNoInteractions(userService);
        }
    }

    // -- GET /api/admin/users/{id} ---------------------------------------------

    @Nested
    @DisplayName("GET /api/admin/users/{id}")
    class GetUserTests {

        @Test
        @DisplayName("should respond 200 with the user when the id exists")
        void getUser_existingId_writesUser() throws Exception {
            // Arrange
            givenAuthenticatedAdmin();
            givenPath("/users/" + USER_ID);
            given(userService.getById(USER_ID)).willReturn(managedUser);
            givenWriter();

            // Act
            doMethod("GET");

            // Assert
            then(response).should().setStatus(HttpServletResponse.SC_OK);
            assertThat(writtenBody())
                    .contains("\"success\":true")
                    .contains("\"email\":\"bob@airline.com\"")
                    .contains("\"role\":\"CUSTOMER_MANAGER\"")
                    .doesNotContain("passwordHash");

            then(userService).should().getById(USER_ID);
            then(userService).shouldHaveNoMoreInteractions();
        }

        @Test
        @DisplayName("should respond 400 when the id is not a valid UUID")
        void getUser_malformedId_writes400() throws Exception {
            // Arrange
            givenAuthenticatedAdmin();
            givenPath("/users/not-a-uuid");
            given(request.getRequestURI()).willReturn("/api/admin/users/not-a-uuid");
            givenWriter();

            // Act
            doMethod("GET");

            // Assert
            then(response).should().setStatus(HttpServletResponse.SC_BAD_REQUEST);
            assertThat(writtenBody())
                    .contains("\"success\":false")
                    .contains("Invalid user ID format");

            verifyNoInteractions(userService);
        }

        @Test
        @DisplayName("should respond 404 when the service cannot find the user")
        void getUser_unknownId_writes404() throws Exception {
            // Arrange
            givenAuthenticatedAdmin();
            givenPath("/users/" + USER_ID);
            given(userService.getById(USER_ID)).willThrow(
                    new com.airline.airlinebackend.exception.ResourceNotFoundException("User", USER_ID.toString()));
            given(request.getRequestURI()).willReturn("/api/admin/users/" + USER_ID);
            givenWriter();

            // Act
            doMethod("GET");

            // Assert
            then(response).should().setStatus(HttpServletResponse.SC_NOT_FOUND);
            assertThat(writtenBody())
                    .contains("\"success\":false")
                    .contains("RESOURCE_NOT_FOUND");
        }
    }

    // -- GET /api/admin/{unknown} ------------------------------------------------

    @Nested
    @DisplayName("GET /api/admin/{unknown}")
    class UnknownGetPathTests {

        @Test
        @DisplayName("should respond 404 for an unrecognized path")
        void unknownPath_writes404() throws Exception {
            // Arrange
            givenAuthenticatedAdmin();
            givenPath("/flights");
            givenWriter();

            // Act
            doMethod("GET");

            // Assert
            // setStatus(404) is called both in the servlet and again inside
            // ServletUtil.writeJsonResponse, so verify at least once.
            then(response).should(atLeastOnce()).setStatus(HttpServletResponse.SC_NOT_FOUND);
            assertThat(writtenBody())
                    .contains("\"success\":false")
                    .contains("Endpoint not found");

            verifyNoInteractions(userService);
        }
    }

    // -- PUT /api/admin/users/{id}/approve|block|unblock -------------------------

    @Nested
    @DisplayName("PUT /api/admin/users/{id}/...")
    class PutUserActionTests {

        @Test
        @DisplayName("should approve the user and respond 200 with the updated user")
        void approveUser_validRequest_writesSuccess() throws Exception {
            // Arrange
            givenAuthenticatedAdmin();
            givenPath("/users/" + USER_ID + "/approve");
            given(userService.getById(USER_ID)).willReturn(managedUser);
            givenWriter();

            // Act
            doMethod("PUT");

            // Assert
            then(response).should().setStatus(HttpServletResponse.SC_OK);
            assertThat(writtenBody())
                    .contains("\"success\":true")
                    .contains("User approved successfully")
                    .contains("\"email\":\"bob@airline.com\"");

            then(userService).should().approveUser(USER_ID, ADMIN_ID);
            then(userService).should().getById(USER_ID);
            then(userService).shouldHaveNoMoreInteractions();
        }

        @Test
        @DisplayName("should block the user and respond 200 with the updated user")
        void blockUser_validRequest_writesSuccess() throws Exception {
            // Arrange
            givenAuthenticatedAdmin();
            givenPath("/users/" + USER_ID + "/block");
            given(userService.getById(USER_ID)).willReturn(managedUser);
            givenWriter();

            // Act
            doMethod("PUT");

            // Assert
            then(response).should().setStatus(HttpServletResponse.SC_OK);
            assertThat(writtenBody())
                    .contains("\"success\":true")
                    .contains("User blocked successfully");

            then(userService).should().blockUser(USER_ID, ADMIN_ID);
            then(userService).should().getById(USER_ID);
            then(userService).shouldHaveNoMoreInteractions();
        }

        @Test
        @DisplayName("should unblock the user and respond 200 with the updated user")
        void unblockUser_validRequest_writesSuccess() throws Exception {
            // Arrange
            givenAuthenticatedAdmin();
            givenPath("/users/" + USER_ID + "/unblock");
            given(userService.getById(USER_ID)).willReturn(managedUser);
            givenWriter();

            // Act
            doMethod("PUT");

            // Assert
            then(response).should().setStatus(HttpServletResponse.SC_OK);
            assertThat(writtenBody())
                    .contains("\"success\":true")
                    .contains("User unblocked successfully");

            then(userService).should().unblockUser(USER_ID, ADMIN_ID);
            then(userService).should().getById(USER_ID);
            then(userService).shouldHaveNoMoreInteractions();
        }

        @Test
        @DisplayName("should respond 400 when the id in the path is not a valid UUID")
        void putAction_malformedId_writes400() throws Exception {
            // Arrange
            givenAuthenticatedAdmin();
            givenPath("/users/not-a-uuid/approve");
            given(request.getRequestURI()).willReturn("/api/admin/users/not-a-uuid/approve");
            givenWriter();

            // Act
            doMethod("PUT");

            // Assert
            then(response).should().setStatus(HttpServletResponse.SC_BAD_REQUEST);
            assertThat(writtenBody())
                    .contains("\"success\":false")
                    .contains("Invalid user ID format");

            verifyNoInteractions(userService);
        }

        @Test
        @DisplayName("should respond 404 for an unrecognized action")
        void putAction_unknownAction_writes404() throws Exception {
            // Arrange
            givenAuthenticatedAdmin();
            givenPath("/users/" + USER_ID + "/teleport");
            givenWriter();

            // Act
            doMethod("PUT");

            // Assert
            then(response).should(atLeastOnce()).setStatus(HttpServletResponse.SC_NOT_FOUND);
            assertThat(writtenBody())
                    .contains("\"success\":false")
                    .contains("Endpoint not found");

            verifyNoInteractions(userService);
        }
    }

    // -- DELETE /api/admin/users/{id} ----------------------------------------------

    @Nested
    @DisplayName("DELETE /api/admin/users/{id}")
    class DeleteUserTests {

        @Test
        @DisplayName("should delete the user and respond 200 with a confirmation message")
        void deleteUser_validRequest_writesSuccess() throws Exception {
            // Arrange
            givenAuthenticatedAdmin();
            givenPath("/users/" + USER_ID);
            givenWriter();

            // Act
            doMethod("DELETE");

            // Assert
            then(response).should().setStatus(HttpServletResponse.SC_OK);
            assertThat(writtenBody())
                    .contains("\"success\":true")
                    .contains("User deleted successfully");

            then(userService).should().deleteUser(USER_ID, ADMIN_ID);
            then(userService).shouldHaveNoMoreInteractions();
        }

        @Test
        @DisplayName("should respond 400 when the id is not a valid UUID")
        void deleteUser_malformedId_writes400() throws Exception {
            // Arrange
            givenAuthenticatedAdmin();
            givenPath("/users/not-a-uuid");
            given(request.getRequestURI()).willReturn("/api/admin/users/not-a-uuid");
            givenWriter();

            // Act
            doMethod("DELETE");

            // Assert
            then(response).should().setStatus(HttpServletResponse.SC_BAD_REQUEST);
            assertThat(writtenBody())
                    .contains("\"success\":false")
                    .contains("Invalid user ID format");

            verifyNoInteractions(userService);
        }

        @Test
        @DisplayName("should respond 404 when the path has no user id segment")
        void deleteUser_noIdInPath_writes404() throws Exception {
            // Arrange
            givenAuthenticatedAdmin();
            givenPath("/");
            givenWriter();

            // Act
            doMethod("DELETE");

            // Assert
            then(response).should(atLeastOnce()).setStatus(HttpServletResponse.SC_NOT_FOUND);
            assertThat(writtenBody())
                    .contains("\"success\":false")
                    .contains("Endpoint not found");

            verifyNoInteractions(userService);
        }
    }

    // -- authentication / authorization guard ----------------------------------------

    @Nested
    @DisplayName("authentication")
    class AuthenticationTests {

        @Test
        @DisplayName("should respond 401 without touching UserService when user attribute is missing")
        void doGet_noUserAttribute_writes401() throws Exception {
            // Arrange
            given(request.getAttribute("user")).willReturn(null);
            givenWriter();

            // Act
            doMethod("GET");

            // Assert
            then(response).should(atLeastOnce()).setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            assertThat(writtenBody())
                    .contains("\"success\":false")
                    .contains("Not authenticated");

            verifyNoInteractions(userService);
        }

        @Test
        @DisplayName("should respond 403 without touching UserService when the user is not an admin")
        void doGet_nonAdminUser_writes403() throws Exception {
            // Arrange
            given(request.getAttribute("user")).willReturn(managedUser); // CUSTOMER_MANAGER
            givenWriter();

            // Act
            doMethod("PUT");

            // Assert
            then(response).should(atLeastOnce()).setStatus(HttpServletResponse.SC_FORBIDDEN);
            assertThat(writtenBody())
                    .contains("\"success\":false")
                    .contains("Admin access required");

            verifyNoInteractions(userService);
        }
    }
}
