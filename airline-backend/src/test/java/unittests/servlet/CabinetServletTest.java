package unittests.servlet;

import com.airline.airlinebackend.dto.request.UpdateCabinetRequest;
import com.airline.airlinebackend.exception.DuplicateResourceException;
import com.airline.airlinebackend.exception.ResourceNotFoundException;
import com.airline.airlinebackend.exception.ValidationException;
import com.airline.airlinebackend.model.User;
import com.airline.airlinebackend.model.enums.Role;
import com.airline.airlinebackend.model.enums.UserStatus;
import com.airline.airlinebackend.service.UserService;
import com.airline.airlinebackend.servlet.CabinetServlet;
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
 * Unit tests for {@link CabinetServlet}.
 *
 * The servlet serves /api/cabinet for the authenticated user's profile:
 * GET returns the freshly loaded profile, PUT updates it. Both rely on the
 * "user" request attribute (set by the security filter) for identification and
 * delegate all domain work to {@link UserService}. These tests mock the
 * collaborators and drive everything through {@code service()}, verifying
 * status codes, JSON bodies, and the payloads handed to the service.
 */
@DisplayName("CabinetServlet")
@ExtendWith(MockitoExtension.class)
class CabinetServletTest {

    @Mock
    private HttpServletRequest request;

    @Mock
    private HttpServletResponse response;

    @Mock
    private PrintWriter writer;

    @Mock
    private UserService userService;

    @InjectMocks
    private CabinetServlet cabinetServlet;

    @Captor
    private ArgumentCaptor<String> bodyCaptor;

    @Captor
    private ArgumentCaptor<UpdateCabinetRequest> updateRequestCaptor;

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

    // doGet()/doPut() have protected access; service() is the public
    // container entry point and dispatches by HTTP method.
    private void doGet() throws Exception {
        given(request.getMethod()).willReturn("GET");
        cabinetServlet.service(request, response);
    }

    private void doPut() throws Exception {
        given(request.getMethod()).willReturn("PUT");
        cabinetServlet.service(request, response);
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

    // -- GET /api/cabinet ------------------------------------------------------

    @Nested
    @DisplayName("GET /api/cabinet")
    class GetCabinetTests {

        @Test
        @DisplayName("should respond 200 with the profile refreshed from the database")
        void getCabinet_authenticatedUser_writesRefreshedProfile() throws Exception {
            // Arrange
            givenAuthenticatedUser();
            // the servlet must serialize the reloaded user, not the stale attribute
            User refreshedUser = User.builder()
                    .id(USER_ID)
                    .name("John Pilot Updated")
                    .email("pilot@airline.com")
                    .role(Role.FLIGHT_MANAGER)
                    .status(UserStatus.ACTIVE)
                    .build();
            given(userService.getById(USER_ID)).willReturn(refreshedUser);
            givenWriter();

            // Act
            doGet();

            // Assert
            then(response).should().setStatus(HttpServletResponse.SC_OK);
            assertThat(writtenBody())
                    .contains("\"success\":true")
                    .contains("\"name\":\"John Pilot Updated\"")
                    .contains("\"email\":\"pilot@airline.com\"")
                    .contains("\"role\":\"FLIGHT_MANAGER\"")
                    .doesNotContain("passwordHash")
                    .doesNotContain("$argon2id$encoded$hash");

            then(userService).should().getById(USER_ID);
        }

        @Test
        @DisplayName("should respond 401 without touching UserService when user attribute is missing")
        void getCabinet_noUserAttribute_writes401() throws Exception {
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

        @Test
        @DisplayName("should respond 404 when the user no longer exists in the database")
        void getCabinet_unknownUser_writes404() throws Exception {
            // Arrange
            givenAuthenticatedUser();
            given(userService.getById(USER_ID))
                    .willThrow(new ResourceNotFoundException("User", USER_ID.toString()));
            given(request.getRequestURI()).willReturn("/api/cabinet");
            givenWriter();

            // Act
            doGet();

            // Assert
            then(response).should().setStatus(HttpServletResponse.SC_NOT_FOUND);
            assertThat(writtenBody())
                    .contains("\"success\":false")
                    .contains("RESOURCE_NOT_FOUND");
        }
    }

    // -- PUT /api/cabinet ------------------------------------------------------

    @Nested
    @DisplayName("PUT /api/cabinet")
    class UpdateCabinetTests {

        @Test
        @DisplayName("should respond 200 with the updated profile and pass deserialized request to service")
        void updateCabinet_validRequest_writesUpdatedProfile() throws Exception {
            // Arrange
            givenAuthenticatedUser();
            givenJsonBody("{\"name\":\"John Pilot Updated\",\"email\":\"newpilot@airline.com\"}");
            User updatedUser = User.builder()
                    .id(USER_ID)
                    .name("John Pilot Updated")
                    .email("newpilot@airline.com")
                    .role(Role.FLIGHT_MANAGER)
                    .status(UserStatus.ACTIVE)
                    .firstLoginCompleted(true)
                    .build();
            given(userService.updateCabinet(eq(USER_ID), any(UpdateCabinetRequest.class)))
                    .willReturn(updatedUser);
            givenWriter();

            // Act
            doPut();

            // Assert
            then(response).should().setStatus(HttpServletResponse.SC_OK);
            assertThat(writtenBody())
                    .contains("\"success\":true")
                    .contains("\"name\":\"John Pilot Updated\"")
                    .contains("\"email\":\"newpilot@airline.com\"")
                    .doesNotContain("passwordHash");

            then(userService).should().updateCabinet(eq(USER_ID), updateRequestCaptor.capture());
            assertThat(updateRequestCaptor.getValue().getName()).isEqualTo("John Pilot Updated");
            assertThat(updateRequestCaptor.getValue().getEmail()).isEqualTo("newpilot@airline.com");
        }

        @Test
        @DisplayName("should respond 401 without touching UserService when user attribute is missing")
        void updateCabinet_noUserAttribute_writes401() throws Exception {
            // Arrange
            given(request.getAttribute("user")).willReturn(null);
            givenWriter();

            // Act
            doPut();

            // Assert
            then(response).should(atLeastOnce()).setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            assertThat(writtenBody())
                    .contains("\"success\":false")
                    .contains("Not authenticated");

            verifyNoInteractions(userService);
        }

        @Test
        @DisplayName("should respond 400 when the update fails validation")
        void updateCabinet_invalidInput_writes400ValidationError() throws Exception {
            // Arrange
            givenAuthenticatedUser();
            givenJsonBody("{\"name\":\"\"}");
            given(userService.updateCabinet(eq(USER_ID), any(UpdateCabinetRequest.class)))
                    .willThrow(new ValidationException("Name must not be blank"));
            given(request.getRequestURI()).willReturn("/api/cabinet");
            givenWriter();

            // Act
            doPut();

            // Assert
            then(response).should().setStatus(HttpServletResponse.SC_BAD_REQUEST);
            assertThat(writtenBody())
                    .contains("\"success\":false")
                    .contains("VALIDATION_ERROR")
                    .contains("Name must not be blank");
        }

        @Test
        @DisplayName("should respond 409 when the new email is already taken")
        void updateCabinet_duplicateEmail_writes409Conflict() throws Exception {
            // Arrange
            givenAuthenticatedUser();
            givenJsonBody("{\"email\":\"taken@airline.com\"}");
            given(userService.updateCabinet(eq(USER_ID), any(UpdateCabinetRequest.class)))
                    .willThrow(new DuplicateResourceException("User", "email", "taken@airline.com"));
            given(request.getRequestURI()).willReturn("/api/cabinet");
            givenWriter();

            // Act
            doPut();

            // Assert
            then(response).should().setStatus(HttpServletResponse.SC_CONFLICT);
            assertThat(writtenBody())
                    .contains("\"success\":false")
                    .contains("DUPLICATE_RESOURCE");
        }

        @Test
        @DisplayName("should respond 500 with INTERNAL_ERROR when the request body is not valid JSON")
        void updateCabinet_malformedJsonBody_writes500InternalError() throws Exception {
            // Arrange
            givenAuthenticatedUser();
            // readJsonBody wraps deserialization failures in a RuntimeException
            // (not a BaseException), so the servlet's catch-all renders 500
            givenJsonBody("{\"name\":\"John Pilot Updated\",\"email\":");
            given(request.getRequestURI()).willReturn("/api/cabinet");
            givenWriter();

            // Act
            doPut();

            // Assert
            then(response).should(atLeastOnce()).setStatus(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
            assertThat(writtenBody())
                    .contains("\"success\":false")
                    .contains("INTERNAL_ERROR")
                    .contains("An unexpected error occurred");

            // body could not be deserialized — UserService is never reached
            verifyNoInteractions(userService);
        }
    }
}
