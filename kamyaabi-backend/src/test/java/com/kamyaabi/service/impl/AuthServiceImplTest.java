package com.kamyaabi.service.impl;

import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier;
import com.google.api.client.json.webtoken.JsonWebSignature;
import com.kamyaabi.dto.response.AuthResponse;
import com.kamyaabi.dto.response.UserResponse;
import com.kamyaabi.entity.User;
import com.kamyaabi.exception.ResourceNotFoundException;
import com.kamyaabi.exception.UnauthorizedException;
import com.kamyaabi.mapper.UserMapper;
import com.kamyaabi.repository.UserDeliveryEstimateRepository;
import com.kamyaabi.repository.UserRepository;
import com.kamyaabi.security.JwtTokenProvider;
import com.kamyaabi.service.DeliveryEstimateService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthServiceImplTest {

    @Mock private UserRepository userRepository;
    @Mock private JwtTokenProvider jwtTokenProvider;
    @Mock private UserMapper userMapper;
    @Mock private DeliveryEstimateService deliveryEstimateService;
    @Mock private UserDeliveryEstimateRepository estimateRepository;
    @Spy private MockEnvironment environment = new MockEnvironment();

    @InjectMocks private AuthServiceImpl authService;

    private User user;
    private UserResponse userResponse;

    @BeforeEach
    void setUp() {
        user = User.builder()
                .id(1L)
                .email("test@kamyaabi.in")
                .name("Test User")
                .avatarUrl("http://avatar.url")
                .googleId("google-123")
                .role(User.Role.USER)
                .build();

        userResponse = UserResponse.builder()
                .id(1L)
                .email("test@kamyaabi.in")
                .name("Test User")
                .avatarUrl("http://avatar.url")
                .role("USER")
                .build();
    }

    @Test
    void googleLogin_nullToken_shouldThrowUnauthorizedException() {
        assertThatThrownBy(() -> authService.googleLogin(null))
                .isInstanceOf(UnauthorizedException.class)
                .hasMessageContaining("Failed to verify Google ID token");
    }

    @Test
    void googleLogin_emptyToken_shouldThrowUnauthorizedException() {
        assertThatThrownBy(() -> authService.googleLogin(""))
                .isInstanceOf(UnauthorizedException.class)
                .hasMessageContaining("Failed to verify Google ID token");
    }

    @Test
    void googleLogin_invalidToken_shouldThrowUnauthorizedException() {
        assertThatThrownBy(() -> authService.googleLogin("invalid-token"))
                .isInstanceOf(UnauthorizedException.class)
                .hasMessageContaining("Failed to verify Google ID token");
    }

    @ParameterizedTest
    @ValueSource(strings = {"prod", "docker", "test", "dev,prod", "local,prod"})
    void googleLoginFromRequest_withoutIdToken_shouldBeRejectedOutsideDevelopment(String profiles) {
        environment.setActiveProfiles(profiles.split(","));

        assertThatThrownBy(() -> authService.googleLoginFromRequest(Map.of("email", "test@kamyaabi.in")))
                .isInstanceOf(UnauthorizedException.class)
                .hasMessage("Google ID token is required");
        assertThatThrownBy(() -> authService.googleLoginFromRequest(Map.of("idToken", " ", "email", "test@kamyaabi.in")))
                .isInstanceOf(UnauthorizedException.class);
        verifyNoInteractions(userRepository, jwtTokenProvider);
    }

    @Test
    void googleLoginFromRequest_withoutAnyProfile_shouldBeRejected() {
        assertThatThrownBy(() -> authService.googleLoginFromRequest(Map.of("email", "test@kamyaabi.in")))
                .isInstanceOf(UnauthorizedException.class);
        verifyNoInteractions(userRepository, jwtTokenProvider);
    }

    @ParameterizedTest
    @ValueSource(strings = {"dev", "local"})
    void googleLoginFromRequest_withoutIdToken_shouldWorkInDevelopment(String profile) {
        environment.setActiveProfiles(profile);
        stubSuccessfulLogin();

        AuthResponse response = authService.googleLoginFromRequest(Map.of("email", "test@kamyaabi.in"));

        assertThat(response.token()).isEqualTo("jwt-token");
    }

    @Test
    void googleLoginFromRequest_verifiedIdToken_shouldUseTokenEmailInProduction() throws Exception {
        environment.setActiveProfiles("prod");
        stubGoogleToken("test@kamyaabi.in", true);
        stubSuccessfulLogin();

        AuthResponse response = authService.googleLoginFromRequest(
                Map.of("idToken", "google-token", "email", "admin@kamyaabi.in"));

        assertThat(response.token()).isEqualTo("jwt-token");
        verify(userRepository, never()).findByEmail("admin@kamyaabi.in");
    }

    @Test
    void googleLogin_unverifiedEmail_shouldBeRejected() throws Exception {
        stubGoogleToken("test@kamyaabi.in", false);

        assertThatThrownBy(() -> authService.googleLogin("google-token"))
                .isInstanceOf(UnauthorizedException.class)
                .hasMessage("Google account email is not verified");
        verifyNoInteractions(userRepository, jwtTokenProvider);
    }

    private void stubGoogleToken(String email, boolean emailVerified) throws Exception {
        GoogleIdToken.Payload payload = new GoogleIdToken.Payload();
        payload.setEmail(email);
        payload.setEmailVerified(emailVerified);
        payload.setSubject("google-123");
        GoogleIdToken token = new GoogleIdToken(new JsonWebSignature.Header(), payload, new byte[0], new byte[0]);
        GoogleIdTokenVerifier verifier = mock(GoogleIdTokenVerifier.class);
        when(verifier.verify("google-token")).thenReturn(token);
        ReflectionTestUtils.setField(authService, "cachedVerifier", verifier);
    }

    private void stubSuccessfulLogin() {
        when(userRepository.findByEmail("test@kamyaabi.in")).thenReturn(Optional.of(user));
        when(jwtTokenProvider.generateToken(1L, "test@kamyaabi.in", "USER")).thenReturn("jwt-token");
        when(userMapper.toResponse(user)).thenReturn(userResponse);
    }

    @Test
    void processGoogleUser_existingUser_shouldReturnAuthResponse() {
        Map<String, Object> userInfo = new HashMap<>();
        userInfo.put("email", "test@kamyaabi.in");
        userInfo.put("name", "Test User");
        userInfo.put("picture", "http://avatar.url");
        userInfo.put("sub", "google-123");

        when(userRepository.findByEmail("test@kamyaabi.in")).thenReturn(Optional.of(user));
        when(userRepository.save(any(User.class))).thenReturn(user);
        when(jwtTokenProvider.generateToken(anyLong(), anyString(), anyString())).thenReturn("jwt-token");
        when(userMapper.toResponse(any(User.class))).thenReturn(userResponse);

        AuthResponse response = authService.processGoogleUser(userInfo);

        assertThat(response.token()).isEqualTo("jwt-token");
        assertThat(response.user()).isEqualTo(userResponse);
        verify(userRepository).findByEmail("test@kamyaabi.in");
    }

    @Test
    void processGoogleUser_newUser_shouldCreateAndReturnAuthResponse() {
        Map<String, Object> userInfo = new HashMap<>();
        userInfo.put("email", "new@kamyaabi.in");
        userInfo.put("name", "New User");
        userInfo.put("picture", "http://new-avatar.url");
        userInfo.put("sub", "google-new");

        when(userRepository.findByEmail("new@kamyaabi.in")).thenReturn(Optional.empty());
        when(userRepository.save(any(User.class))).thenReturn(user);
        when(jwtTokenProvider.generateToken(anyLong(), anyString(), anyString())).thenReturn("jwt-token");
        when(userMapper.toResponse(any(User.class))).thenReturn(userResponse);

        AuthResponse response = authService.processGoogleUser(userInfo);

        assertThat(response.token()).isEqualTo("jwt-token");
        verify(userRepository, atLeastOnce()).save(any(User.class));
    }

    @Test
    void processGoogleUser_existingUserWithUpdatedInfo_shouldUpdateUser() {
        Map<String, Object> userInfo = new HashMap<>();
        userInfo.put("email", "test@kamyaabi.in");
        userInfo.put("name", "Updated Name");
        userInfo.put("picture", "http://new-avatar.url");
        userInfo.put("sub", "new-google-id");

        when(userRepository.findByEmail("test@kamyaabi.in")).thenReturn(Optional.of(user));
        when(userRepository.save(any(User.class))).thenReturn(user);
        when(jwtTokenProvider.generateToken(anyLong(), anyString(), anyString())).thenReturn("jwt-token");
        when(userMapper.toResponse(any(User.class))).thenReturn(userResponse);

        authService.processGoogleUser(userInfo);

        verify(userRepository, atLeastOnce()).save(any(User.class));
    }

    @Test
    void getCurrentUser_existingUser_shouldReturnUserResponse() {
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));
        when(userMapper.toResponse(user)).thenReturn(userResponse);

        UserResponse response = authService.getCurrentUser(1L);

        assertThat(response.email()).isEqualTo("test@kamyaabi.in");
    }

    @Test
    void getCurrentUser_notFound_shouldThrowException() {
        when(userRepository.findById(999L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> authService.getCurrentUser(999L))
                .isInstanceOf(ResourceNotFoundException.class);
    }
}
