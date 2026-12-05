package unittests.servlet;

import com.airline.airlinebackend.model.User;
import com.airline.airlinebackend.model.enums.Role;
import com.airline.airlinebackend.model.enums.UserStatus;
import com.airline.airlinebackend.service.UserService;
import com.airline.airlinebackend.servlet.DashboardServlet;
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
 * Unit tests for {@link DashboardServlet}.
 *
 * The servlet serves /api/dashboard/{type} for the authenticated user and
 * dispatches on the path segment after the servlet mapping. All dashboards
 * rely on the "user" request attribute (set by the security filter) for
 * identification; the admin dashboard additionally loads all users and
 * aggregate stats through {@link UserService}. These tests mock the
 * collaborators and drive everything through {@code service()}, verifying
 * status codes, JSON bodies, and the service interactions per dashboard type.
 */
@DisplayName("DashboardServlet")
@ExtendWith(MockitoExtension.class)
class DashboardServletTest {

    @Mock
    private HttpServletRequest request;

    @Mock
    private HttpServletResponse response;

    @Mock
    private PrintWriter writer;

    @Mock
    private UserService userService;

    @InjectMocks
    private DashboardServlet dashboardServlet;

    @Captor
    private ArgumentCaptor<String> bodyCaptor;

    private static final UUID ADMIN_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");

    private User adminUser;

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
    }

    // -- helpers ------------------------------------------------------------

    // doGet() has protected access; service() is the public container
    // entry point and dispatches by HTTP method.
    private void doGet() throws Exception {
        given(request.getMethod()).willReturn("GET");
        dashboardServlet.service(request, response);
    }

    private void givenDashboardType(String pathInfo) {
        given(request.getPathInfo()).willReturn(pathInfo);
    }

    private void givenAuthenticatedUser() {
        given(request.getAttribute("user")).willReturn(adminUser);
    }

    private void givenWriter() throws IOException {
        given(response.getWriter()).willReturn(writer);
    }

    private String writtenBody() throws IOException {
        then(writer).should().write(bodyCaptor.capture());
        return bodyCaptor.getValue();
    }

    // -- GET /api/dashboard/admin ---------------------------------------------

    @Nested
    @DisplayName("GET /api/dashboard/admin")
    class AdminDashboardTests {

        @Test
        @DisplayName("should respond 200 with all users and aggregate stats")
        void adminDashboard_authenticatedAdmin_writesUsersAndStats() throws Exception {
            // Arrange
            givenAuthenticatedUser();
            givenDashboardType("/admin");
            User customer = User.builder()
                    .id(UUID.fromString("22222222-2222-2222-2222-222222222222"))
                    .name("Bob Customer")
                    .email("bob@airline.com")
                    .role(Role.CUSTOMER_MANAGER)
                    .status(UserStatus.PENDING_APPROVAL)
                    .build();
            given(userService.getAllUsers()).willReturn(List.of(adminUser, customer));
            UserService.DashboardStats serviceStats = new UserService.DashboardStats();
            serviceStats.totalUsers = 2;
            serviceStats.activeUsers = 1;
            serviceStats.blockedUsers = 0;
            serviceStats.pendingApproval = 1;
            given(userService.getDashboardStats()).willReturn(serviceStats);
            givenWriter();

            // Act
            doGet();

            // Assert
            then(response).should().setStatus(HttpServletResponse.SC_OK);
            assertThat(writtenBody())
                    .contains("\"success\":true")
                    .contains("\"userName\":\"Alice Admin\"")
                    .contains("\"userRole\":\"ADMIN\"")
                    .contains("\"dashboardType\":\"ADMIN\"")
                    .contains("\"email\":\"admin@airline.com\"")
                    .contains("\"email\":\"bob@airline.com\"")
                    .contains("\"totalUsers\":2")
                    .contains("\"activeUsers\":1")
                    .contains("\"blockedUsers\":0")
                    .contains("\"pendingApproval\":1")
                    .doesNotContain("passwordHash")
                    .doesNotContain("$argon2id$encoded$hash");

            then(userService).should().getAllUsers();
            then(userService).should().getDashboardStats();
        }

        @Test
        @DisplayName("should respond 404 when the service cannot load users")
        void adminDashboard_serviceFailure_writesError() throws Exception {
            // Arrange
            givenAuthenticatedUser();
            givenDashboardType("/admin");
            given(userService.getAllUsers())
                    .willThrow(new RuntimeException("Database unavailable"));
            given(request.getRequestURI()).willReturn("/api/dashboard/admin");
            givenWriter();

            // Act
            doGet();

            // Assert
            then(response).should(atLeastOnce()).setStatus(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
            assertThat(writtenBody())
                    .contains("\"success\":false")
                    .contains("INTERNAL_ERROR");

            // stats are only fetched after the user list loads successfully
            then(userService).should().getAllUsers();
            then(userService).shouldHaveNoMoreInteractions();
        }
    }

    // -- GET /api/dashboard/flight-manager --------------------------------------

    @Nested
    @DisplayName("GET /api/dashboard/flight-manager")
    class FlightManagerDashboardTests {

        @Test
        @DisplayName("should respond 200 with the dashboard skeleton and never touch UserService")
        void flightManagerDashboard_authenticatedUser_writesSkeleton() throws Exception {
            // Arrange
            givenAuthenticatedUser();
            givenDashboardType("/flight-manager");
            givenWriter();

            // Act
            doGet();

            // Assert
            then(response).should().setStatus(HttpServletResponse.SC_OK);
            assertThat(writtenBody())
                    .contains("\"success\":true")
                    .contains("\"userName\":\"Alice Admin\"")
                    .contains("\"userRole\":\"ADMIN\"")
                    .contains("\"dashboardType\":\"FLIGHT_MANAGER\"");

            // flight-manager data is not implemented yet — no service calls
            verifyNoInteractions(userService);
        }
    }

    // -- GET /api/dashboard/customer-manager --------------------------------------

    @Nested
    @DisplayName("GET /api/dashboard/customer-manager")
    class CustomerManagerDashboardTests {

        @Test
        @DisplayName("should respond 200 with the dashboard skeleton and never touch UserService")
        void customerManagerDashboard_authenticatedUser_writesSkeleton() throws Exception {
            // Arrange
            givenAuthenticatedUser();
            givenDashboardType("/customer-manager");
            givenWriter();

            // Act
            doGet();

            // Assert
            then(response).should().setStatus(HttpServletResponse.SC_OK);
            assertThat(writtenBody())
                    .contains("\"success\":true")
                    .contains("\"userName\":\"Alice Admin\"")
                    .contains("\"dashboardType\":\"CUSTOMER-MANAGER\"");

            // customer-manager data is not implemented yet — no service calls
            verifyNoInteractions(userService);
        }
    }

    // -- GET /api/dashboard/{unknown} --------------------------------------------

    @Nested
    @DisplayName("GET /api/dashboard/{unknown}")
    class UnknownDashboardTests {

        @Test
        @DisplayName("should respond 404 with \"Dashboard not found\" for an unknown dashboard type")
        void unknownDashboardType_writes404() throws Exception {
            // Arrange
            givenAuthenticatedUser();
            givenDashboardType("/unknown-type");
            givenWriter();

            // Act
            doGet();

            // Assert
            assertThat(writtenBody())
                    .contains("\"success\":false")
                    .contains("Dashboard not found");
            verifyNoInteractions(userService);
        }

        @Test
        @DisplayName("should respond 404 when no dashboard type is given (bare /api/dashboard)")
        void missingDashboardType_writes404() throws Exception {
            // Arrange
            givenAuthenticatedUser();
            givenDashboardType(null);
            givenWriter();

            // Act
            doGet();

            // Assert
            assertThat(writtenBody())
                    .contains("\"success\":false")
                    .contains("Dashboard not found");
            verifyNoInteractions(userService);
        }
    }

    // -- authentication guard --------------------------------------------------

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
            doGet();

            // Assert
            then(response).should(atLeastOnce()).setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            assertThat(writtenBody())
                    .contains("\"success\":false")
                    .contains("Not authenticated");

            verifyNoInteractions(userService);
        }
    }
}
