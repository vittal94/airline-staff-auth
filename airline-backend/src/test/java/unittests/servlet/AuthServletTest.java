package unittests.servlet;

import com.airline.airlinebackend.dto.request.ChangePasswordRequest;
import com.airline.airlinebackend.dto.request.LoginRequest;
import com.airline.airlinebackend.dto.request.RegisterRequest;
import com.airline.airlinebackend.exception.AuthenticationException;
import com.airline.airlinebackend.model.User;
import com.airline.airlinebackend.model.enums.Role;
import com.airline.airlinebackend.model.enums.UserStatus;
import com.airline.airlinebackend.security.CsrfTokenService;
import com.airline.airlinebackend.security.PostgresSessionStore;
import com.airline.airlinebackend.service.AuthService;
import com.airline.airlinebackend.service.UserService;
import com.airline.airlinebackend.servlet.AuthServlet;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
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

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * Unit tests for {@link AuthServlet}.
 *
 * The servlet routes /api/auth/* requests by path action to auth handlers and
 * delegates all domain work to {@link AuthService}, {@link UserService},
 * {@link CsrfTokenService}. These tests mock the collaborators and drive
 * everything through {@code service()}, verifying status codes, JSON bodies,
 * and the request payloads handed to the services.
 */
@DisplayName("AuthServlet")
@ExtendWith(MockitoExtension.class)
class AuthServletTest {

    @Mock
    private HttpServletRequest request;

    @Mock
    private HttpServletResponse response;

    @Mock
    private PrintWriter writer;

    @Mock
    private AuthService authService;

    @Mock
    private UserService userService;

    @Mock
    private PostgresSessionStore sessionStore;

    @Mock
    private CsrfTokenService csrfTokenService;

    @InjectMocks
    private AuthServlet authServlet;

    @Captor
    private ArgumentCaptor<String> bodyCaptor;

    @Captor
    private ArgumentCaptor<LoginRequest> loginRequestCaptor;

    @Captor
    private ArgumentCaptor<RegisterRequest> registerRequestCaptor;

    private static final UUID USER_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");

    private User activeUser;

    @BeforeEach
    void setUp() {
        activeUser = User.builder()
                .id(USER_ID)
                .name("John Pilot")
                .email("pilot@airline.com")
                .passwordHash("$argon2id$encoded$hash")
                .role(Role.FLIGHT_MANAGER)
                .status(UserStatus.ACTIVE)
                .build();
    }

    // -- helpers ------------------------------------------------------------

    // doPost()/doGet() have protected access; service() is the public
    // container entry point and dispatches by HTTP method.
    private void doPost() throws Exception {
        given(request.getMethod()).willReturn("POST");
        authServlet.service(request, response);
    }

    private void doGet() throws Exception {
        given(request.getMethod()).willReturn("GET");
        authServlet.service(request, response);
    }

    private void givenAction(String action) {
        given(request.getPathInfo()).willReturn("/" + action);
    }

    private void givenJsonBody(String json) throws IOException {
        ByteArrayInputStream buffer = new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8));
        given(request.getInputStream()).willReturn(new ServletInputStream() {
            @Override
            public boolean isFinished() {
                return buffer.available() == 0;
            }

            @Override
            public boolean isReady() {
                return true;
            }

            @Override
            public void setReadListener(ReadListener listener) {
                // no-op for synchronous reads
            }

            @Override
            public int read() {
                return buffer.read();
            }
        });
    }

    private void givenWriter() throws IOException {
        given(response.getWriter()).willReturn(writer);
    }

    private void givenAuthenticatedUser() {
        given(request.getAttribute("user")).willReturn(activeUser);
    }

    private String writtenBody() throws IOException {
        then(writer).should().write(bodyCaptor.capture());
        return bodyCaptor.getValue();
    }

    // -- POST /login ---------------------------------------------------------

    @Nested
    @DisplayName("POST /login")
    class LoginTests {

        @Test
        @DisplayName("should respond 200 with user payload, new CSRF token, and deserialized credentials")
        void login_validCredentials_writesUserAndGeneratesCsrfToken() throws Exception {
            // Arrange
            givenAction("login");
            givenJsonBody("{\"email\":\"pilot@airline.com\",\"password\":\"S3cret!pass\"}");
            given(authService.login(any(LoginRequest.class), eq(request), eq(response), eq(sessionStore)))
                    .willReturn(activeUser);
            givenWriter();

            // Act
            doPost();

            // Assert
            then(response).should().setStatus(HttpServletResponse.SC_OK);
            String body = writtenBody();
            assertThat(body)
                    .contains("\"success\":true")
                    .contains("\"email\":\"pilot@airline.com\"")
                    .contains("\"role\":\"FLIGHT_MANAGER\"")
                    .doesNotContain("passwordHash")
                    .doesNotContain("$argon2id$encoded$hash");

            then(authService).should().login(loginRequestCaptor.capture(),
                    eq(request), eq(response), eq(sessionStore));
            assertThat(loginRequestCaptor.getValue().getEmail()).isEqualTo("pilot@airline.com");
            assertThat(loginRequestCaptor.getValue().getPassword()).isEqualTo("S3cret!pass");

            // a fresh CSRF token must be issued after login
            then(csrfTokenService).should().generateToken(response);
        }

        @Test
        @DisplayName("should respond 401 with error payload when credentials are invalid")
        void login_invalidCredentials_writes401Error() throws Exception {
            // Arrange
            givenAction("login");
            givenJsonBody("{\"email\":\"pilot@airline.com\",\"password\":\"wrong\"}");
            given(authService.login(any(LoginRequest.class), eq(request), eq(response), eq(sessionStore)))
                    .willThrow(new AuthenticationException("Invalid email or password"));
            given(request.getRequestURI()).willReturn("/api/auth/login");
            givenWriter();

            // Act
            doPost();

            // Assert
            then(response).should().setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            assertThat(writtenBody())
                    .contains("\"success\":false")
                    .contains("Invalid email or password");

            // login failed — no CSRF token must be issued
            then(csrfTokenService).shouldHaveNoInteractions();
        }

        @Test
        @DisplayName("should respond 500 with INTERNAL_ERROR when the request body is not valid JSON")
        void login_malformedJsonBody_writes500InternalError() throws Exception {
            // Arrange
            givenAction("login");
            // readJsonBody wraps deserialization failures in a RuntimeException
            // (not a BaseException), so the servlet's catch-all renders 500
            givenJsonBody("{\"email\":\"pilot@airline.com\",\"password\":");
            given(request.getRequestURI()).willReturn("/api/auth/login");
            givenWriter();

            // Act
            doPost();

            // Assert
            then(response).should(atLeastOnce()).setStatus(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
            assertThat(writtenBody())
                    .contains("\"success\":false")
                    .contains("INTERNAL_ERROR")
                    .contains("An unexpected error occurred");

            // body could not be deserialized — AuthService is never reached
            verifyNoInteractions(authService);
            then(csrfTokenService).shouldHaveNoInteractions();
        }
    }

    // -- POST /logout --------------------------------------------------------

    @Nested
    @DisplayName("POST /logout")
    class LogoutTests {

        @Test
        @DisplayName("should invalidate session, clear CSRF cookie, and respond 200")
        void logout_authenticatedUser_clearsSessionAndCsrfToken() throws Exception {
            // Arrange
            givenAction("logout");
            givenWriter();

            // Act
            doPost();

            // Assert
            then(authService).should().logout(request, response, sessionStore);
            then(csrfTokenService).should().clearToken(response);

            then(response).should().setStatus(HttpServletResponse.SC_OK);
            assertThat(writtenBody())
                    .contains("\"success\":true")
                    .contains("Logout successful");
        }
    }

    // -- POST /register ------------------------------------------------------

    @Nested
    @DisplayName("POST /register")
    class RegisterTests {

        @Test
        @DisplayName("should respond 201 with user payload and pass deserialized request to service")
        void register_validRequest_writesCreatedUser() throws Exception {
            // Arrange
            givenAction("register");
            givenJsonBody("""
                    {"email":"new@airline.com","password":"S3cret!pass",
                     "confirmPassword":"S3cret!pass","role":"FLIGHT_MANAGER"}""");
            given(userService.register(any(RegisterRequest.class))).willReturn(activeUser);
            givenWriter();

            // Act
            doPost();

            // Assert
            then(response).should().setStatus(HttpServletResponse.SC_CREATED);
            assertThat(writtenBody())
                    .contains("\"success\":true")
                    .contains("\"email\":\"pilot@airline.com\"");

            then(userService).should().register(registerRequestCaptor.capture());
            assertThat(registerRequestCaptor.getValue().getEmail()).isEqualTo("new@airline.com");
            assertThat(registerRequestCaptor.getValue().getRole()).isEqualTo("FLIGHT_MANAGER");
        }
    }

    // -- POST /change-password ------------------------------------------------

    @Nested
    @DisplayName("POST /change-password")
    class ChangePasswordTests {

        @Test
        @DisplayName("should respond 200 and delegate to AuthService when user attribute is present")
        void changePassword_authenticatedUser_delegatesToAuthService() throws Exception {
            // Arrange
            givenAction("change-password");
            givenAuthenticatedUser();
            givenJsonBody("{\"oldPassword\":\"Old!1234\",\"newPassword\":\"New!5678\"}");
            givenWriter();

            // Act
            doPost();

            // Assert
            then(authService).should().changePassword(
                    USER_ID, "Old!1234", "New!5678", request, response, sessionStore);

            then(response).should().setStatus(HttpServletResponse.SC_OK);
            assertThat(writtenBody())
                    .contains("\"success\":true")
                    .contains("Password changed successful");
        }

        @Test
        @DisplayName("should respond 401 without touching AuthService when user attribute is missing")
        void changePassword_noUserAttribute_writes401() throws Exception {
            // Arrange
            givenAction("change-password");
            given(request.getAttribute("user")).willReturn(null);
            givenWriter();

            // Act
            doPost();

            // Assert
            then(response).should(atLeastOnce()).setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            assertThat(writtenBody())
                    .contains("\"success\":false")
                    .contains("Not authenticated");

            verifyNoInteractions(authService);
        }
    }

    // -- POST /resend-confirmation -------------------------------------------

    @Nested
    @DisplayName("POST /resend-confirmation")
    class ResendConfirmationTests {

        @Test
        @DisplayName("should respond 200 with an enumeration-safe message regardless of email state")
        void resendConfirmation_anyEmail_writesGenericSuccessMessage() throws Exception {
            // Arrange
            givenAction("resend-confirmation");
            givenJsonBody("{\"email\":\"pending@airline.com\"}");
            givenWriter();

            // Act
            doPost();

            // Assert
            then(userService).should().resendConfirmationEmail("pending@airline.com");

            then(response).should().setStatus(HttpServletResponse.SC_OK);
            assertThat(writtenBody())
                    .contains("\"success\":true")
                    .contains("If the email exists and is pending confirmation, "
                            + "a new confirmation email has been sent.");
        }
    }

    // -- GET /confirm-email ----------------------------------------------------

    @Nested
    @DisplayName("GET /confirm-email")
    class ConfirmEmailTests {

        @Test
        @DisplayName("should respond 200 and confirm user when token parameter is present")
        void confirmEmail_validToken_delegatesToUserService() throws Exception {
            // Arrange
            givenAction("confirm-email");
            given(request.getParameter("token")).willReturn("confirmation-token-123");
            givenWriter();

            // Act
            doGet();

            // Assert
            then(userService).should().confirmEmail("confirmation-token-123");

            then(response).should().setStatus(HttpServletResponse.SC_OK);
            assertThat(writtenBody())
                    .contains("\"success\":true")
                    .contains("Email confirmation successful");
        }

        @Test
        @DisplayName("should respond 400 when token parameter is missing")
        void confirmEmail_missingToken_writes400() throws Exception {
            // Arrange
            givenAction("confirm-email");
            given(request.getParameter("token")).willReturn(null);
            givenWriter();

            // Act
            doGet();

            // Assert
            then(response).should(atLeastOnce()).setStatus(HttpServletResponse.SC_BAD_REQUEST);
            assertThat(writtenBody())
                    .contains("\"success\":false")
                    .contains("Token is required");

            verifyNoInteractions(userService);
        }

        @Test
        @DisplayName("should respond 400 when token parameter is blank")
        void confirmEmail_blankToken_writes400() throws Exception {
            // Arrange
            givenAction("confirm-email");
            given(request.getParameter("token")).willReturn("   ");
            givenWriter();

            // Act
            doGet();

            // Assert
            then(response).should(atLeastOnce()).setStatus(HttpServletResponse.SC_BAD_REQUEST);
            assertThat(writtenBody())
                    .contains("\"success\":false")
                    .contains("Token is required");

            verifyNoInteractions(userService);
        }
    }

    // -- GET /me ---------------------------------------------------------------

    @Nested
    @DisplayName("GET /me")
    class GetCurrentUserTests {

        @Test
        @DisplayName("should respond 200 with the authenticated user payload")
        void getCurrentUser_authenticatedUser_writesUserPayload() throws Exception {
            // Arrange
            givenAction("me");
            givenAuthenticatedUser();
            givenWriter();

            // Act
            doGet();

            // Assert
            then(response).should().setStatus(HttpServletResponse.SC_OK);
            assertThat(writtenBody())
                    .contains("\"success\":true")
                    .contains("\"email\":\"pilot@airline.com\"")
                    .doesNotContain("passwordHash");
        }

        @Test
        @DisplayName("should respond 401 when user attribute is missing")
        void getCurrentUser_noUserAttribute_writes401() throws Exception {
            // Arrange
            givenAction("me");
            given(request.getAttribute("user")).willReturn(null);
            givenWriter();

            // Act
            doGet();

            // Assert
            then(response).should(atLeastOnce()).setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            assertThat(writtenBody())
                    .contains("\"success\":false")
                    .contains("Not authenticated");
        }
    }

    // -- GET /csrf-token --------------------------------------------------------

    @Nested
    @DisplayName("GET /csrf-token")
    class GetCsrfTokenTests {

        @Test
        @DisplayName("should respond 200 with the generated token in the payload")
        void getCsrfToken_anyRequest_writesGeneratedToken() throws Exception {
            // Arrange
            givenAction("csrf-token");
            given(csrfTokenService.generateToken(response)).willReturn("test-csrf-token");
            givenWriter();

            // Act
            doGet();

            // Assert
            then(response).should().setStatus(HttpServletResponse.SC_OK);
            assertThat(writtenBody())
                    .contains("\"success\":true")
                    .contains("\"csrfToken\":\"test-csrf-token\"");
        }
    }

    // -- unknown actions ---------------------------------------------------------

    @Nested
    @DisplayName("unknown actions")
    class UnknownActionTests {

        @Test
        @DisplayName("should respond 404 for an unknown POST action")
        void doPost_unknownAction_writes404() throws Exception {
            // Arrange
            givenAction("unknown");
            givenWriter();

            // Act
            doPost();

            // Assert
            then(response).should(atLeastOnce()).setStatus(HttpServletResponse.SC_NOT_FOUND);
            assertThat(writtenBody())
                    .contains("\"success\":false")
                    .contains("Endpoint not found");
        }

        @Test
        @DisplayName("should respond 404 for an unknown GET action")
        void doGet_unknownAction_writes404() throws Exception {
            // Arrange
            givenAction("unknown");
            givenWriter();

            // Act
            doGet();

            // Assert
            then(response).should(atLeastOnce()).setStatus(HttpServletResponse.SC_NOT_FOUND);
            assertThat(writtenBody())
                    .contains("\"success\":false")
                    .contains("Endpoint not found");
        }

        @Test
        @DisplayName("should respond 404 when the path has no action segment")
        void doPost_noActionSegment_writes404() throws Exception {
            // Arrange
            given(request.getPathInfo()).willReturn("/");
            givenWriter();

            // Act
            doPost();

            // Assert
            then(response).should(atLeastOnce()).setStatus(HttpServletResponse.SC_NOT_FOUND);
            assertThat(writtenBody()).contains("Endpoint not found");
        }
    }
}
