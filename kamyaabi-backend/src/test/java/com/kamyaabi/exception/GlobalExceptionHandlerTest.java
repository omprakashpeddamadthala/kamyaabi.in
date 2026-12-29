package com.kamyaabi.exception;

import com.kamyaabi.config.CorrelationIdFilter;
import com.kamyaabi.dto.response.ApiErrorResponse;
import com.kamyaabi.email.ErrorAlertService;
import org.apache.catalina.connector.ClientAbortException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.validation.BeanPropertyBindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler(emptyProvider());
    private MockHttpServletRequest request;

    @SuppressWarnings("unchecked")
    private static ObjectProvider<ErrorAlertService> emptyProvider() {
        ObjectProvider<ErrorAlertService> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(null);
        return provider;
    }

    @BeforeEach
    void setUp() {
        request = new MockHttpServletRequest();
        request.setRequestURI("/api/test");
        MDC.put(CorrelationIdFilter.MDC_KEY, "test-trace-id");
    }

    @AfterEach
    void tearDown() {
        MDC.clear();
    }

    @Test
    void handleResourceNotFound_shouldReturn404WithTraceId() {
        ResponseEntity<ApiErrorResponse> response = handler.handleResourceNotFound(
                new ResourceNotFoundException("Product not found"), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        ApiErrorResponse body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.status()).isEqualTo(404);
        assertThat(body.error()).isEqualTo("Not Found");
        assertThat(body.message()).isEqualTo("Product not found");
        assertThat(body.path()).isEqualTo("/api/test");
        assertThat(body.traceId()).isEqualTo("test-trace-id");
        assertThat(body.timestamp()).isNotNull();
        assertThat(body.fieldErrors()).isNull();
    }

    @Test
    void handleBadRequest_shouldReturn400() {
        ResponseEntity<ApiErrorResponse> response = handler.handleBadRequest(
                new BadRequestException("Invalid input"), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().message()).isEqualTo("Invalid input");
    }

    @Test
    void handleDuplicateResource_shouldReturn409() {
        ResponseEntity<ApiErrorResponse> response = handler.handleDuplicateResource(
                new DuplicateResourceException("Category already exists"), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().message()).isEqualTo("Category already exists");
    }

    @Test
    void handlePayment_shouldReturn400() {
        ResponseEntity<ApiErrorResponse> response = handler.handlePayment(
                new PaymentException("Payment failed"), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().message()).isEqualTo("Payment failed");
    }

    @Test
    void handleBusiness_shouldReturn422() {
        ResponseEntity<ApiErrorResponse> response = handler.handleBusiness(
                new BusinessException("Cannot cancel shipped order"), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNPROCESSABLE_ENTITY);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().message()).isEqualTo("Cannot cancel shipped order");
    }

    @Test
    void handleUnauthorized_shouldReturn401() {
        ResponseEntity<ApiErrorResponse> response = handler.handleUnauthorized(
                new UnauthorizedException("Token expired"), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().message()).isEqualTo("Token expired");
    }

    @Test
    void handleAccessDenied_shouldReturn403WithSanitisedMessage() {
        ResponseEntity<ApiErrorResponse> response = handler.handleAccessDenied(
                new AccessDeniedException("Forbidden"), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().message()).isEqualTo("Access denied");
    }

    @Test
    void handleValidation_shouldReturn400WithFieldErrors() throws NoSuchMethodException {
        BeanPropertyBindingResult bindingResult = new BeanPropertyBindingResult(new Object(), "object");
        bindingResult.addError(new FieldError("object", "name", "must not be blank"));
        bindingResult.addError(new FieldError("object", "price", "must be positive"));
        MethodParameter parameter = new MethodParameter(
                this.getClass().getDeclaredMethod("handleValidation_shouldReturn400WithFieldErrors"), -1);
        MethodArgumentNotValidException ex = new MethodArgumentNotValidException(parameter, bindingResult);

        ResponseEntity<ApiErrorResponse> response = handler.handleValidation(ex, request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        ApiErrorResponse body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.message()).isEqualTo("Validation failed");
        assertThat(body.fieldErrors())
                .containsEntry("name", "must not be blank")
                .containsEntry("price", "must be positive");
    }

    @Test
    void handleClientAbort_shouldNotThrow() {
        handler.handleClientAbort(new ClientAbortException(new IOException("Broken pipe")));
    }

    @Test
    void handleMaxUploadSize_shouldReturn413WithStableMessage() {
        ResponseEntity<ApiErrorResponse> response = handler.handleMaxUploadSize(
                new MaxUploadSizeExceededException(10L * 1024 * 1024), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.PAYLOAD_TOO_LARGE);
        ApiErrorResponse body = response.getBody();
        assertThat(body).isNotNull();
        assertThat(body.status()).isEqualTo(413);
        assertThat(body.message()).isEqualTo("Uploaded file exceeds the configured size limit");
        assertThat(body.traceId()).isEqualTo("test-trace-id");
    }

    @Test
    void handleGeneric_shouldReturn500WithSanitisedMessage() {
        ResponseEntity<ApiErrorResponse> response = handler.handleGeneric(
                new RuntimeException("Something went wrong"), request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().message()).contains("unexpected error");
        assertThat(response.getBody().traceId()).isEqualTo("test-trace-id");
    }
}
