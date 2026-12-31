package com.fleetledger.config;

import jakarta.persistence.OptimisticLockException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.orm.jpa.JpaSystemException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<?> handleValidation(
            MethodArgumentNotValidException ex,
            HttpServletRequest request
    ) {
        Map<String, String> fieldErrors = new LinkedHashMap<>();
        for (FieldError fe : ex.getBindingResult().getFieldErrors()) {
            fieldErrors.putIfAbsent(
                    fe.getField(),
                    fe.getDefaultMessage() != null ? fe.getDefaultMessage() : "Invalid value"
            );
        }
        Map<String, Object> body = errorBody(400, "Validation failed", request);
        body.put("fields", fieldErrors);
        return jsonResponse(HttpStatus.BAD_REQUEST, null, body);
    }

    @ExceptionHandler({
            ConstraintViolationException.class,
            MissingServletRequestParameterException.class
    })
    public ResponseEntity<?> handleConstraintViolation(
            Exception ex,
            HttpServletRequest request
    ) {
        return jsonResponse(
                HttpStatus.BAD_REQUEST,
                null,
                errorBody(400, "Invalid request parameter", request)
        );
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<?> handleUnreadableBody(
            HttpMessageNotReadableException ex,
            HttpServletRequest request
    ) {
        return jsonResponse(
                HttpStatus.BAD_REQUEST,
                null,
                errorBody(400, "Malformed request payload", request)
        );
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<?> handleUnsupportedMediaType(
            HttpMediaTypeNotSupportedException ex,
            HttpServletRequest request
    ) {
        return jsonResponse(
                HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                null,
                errorBody(415, "Unsupported media type", request)
        );
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<?> handleMaxUpload(
            MaxUploadSizeExceededException ex,
            HttpServletRequest request
    ) {
        return jsonResponse(
                HttpStatus.PAYLOAD_TOO_LARGE,
                null,
                errorBody(413, "Uploaded file exceeds size limit", request)
        );
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<?> handleBadRequest(
            IllegalArgumentException ex,
            HttpServletRequest request
    ) {
        String message = (ex.getMessage() != null && !ex.getMessage().isBlank())
                ? ex.getMessage()
                : "Invalid request";
        return jsonResponse(HttpStatus.BAD_REQUEST, null, errorBody(400, message, request));
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<?> handleIllegalState(
            IllegalStateException ex,
            HttpServletRequest request
    ) {
        String raw = ex.getMessage() != null ? ex.getMessage().trim() : "";
        String lower = raw.toLowerCase(Locale.ROOT);
        if (lower.contains("not configured") || lower.contains("credentials")) {
            return jsonResponse(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    null,
                    errorBody(503, "Service is not configured", request)
            );
        }
        String message = raw.isEmpty() ? "Request conflicts with current state" : raw;
        return jsonResponse(HttpStatus.CONFLICT, null, errorBody(409, message, request));
    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<?> handleUnauthorized(
            AuthenticationException ex,
            HttpServletRequest request
    ) {
        return jsonResponse(HttpStatus.UNAUTHORIZED, null, errorBody(401, "Unauthorized", request));
    }

    @ExceptionHandler({
            AccessDeniedException.class,
            AuthorizationDeniedException.class,
            SecurityException.class
    })
    public ResponseEntity<?> handleForbidden(
            Exception ex,
            HttpServletRequest request
    ) {
        return jsonResponse(HttpStatus.FORBIDDEN, null, errorBody(403, "Access denied", request));
    }

    @ExceptionHandler({
            NoResourceFoundException.class,
            NoHandlerFoundException.class
    })
    public ResponseEntity<?> handleNotFound(
            Exception ex,
            HttpServletRequest request
    ) {
        return jsonResponse(HttpStatus.NOT_FOUND, null, errorBody(404, "Resource not found", request));
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<?> handleMethodNotAllowed(
            HttpRequestMethodNotSupportedException ex,
            HttpServletRequest request
    ) {
        HttpHeaders headers = new HttpHeaders();
        Set<HttpMethod> supported = ex.getSupportedHttpMethods();
        if (supported != null && !supported.isEmpty()) {
            headers.setAllow(supported);
        }
        String message = (ex.getMethod() != null && !ex.getMethod().isBlank())
                ? "HTTP method '" + ex.getMethod() + "' is not supported for this endpoint"
                : "Method not allowed";
        return jsonResponse(HttpStatus.METHOD_NOT_ALLOWED, headers, errorBody(405, message, request));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<?> handleResponseStatus(
            ResponseStatusException ex,
            HttpServletRequest request
    ) {
        HttpStatusCode code = ex.getStatusCode();
        String reason = (ex.getReason() != null && !ex.getReason().isBlank())
                ? ex.getReason()
                : code.toString();
        HttpHeaders headers = new HttpHeaders();
        headers.putAll(ex.getHeaders());
        return jsonResponse(code, headers, errorBody(code.value(), reason, request));
    }

    @ExceptionHandler(AsyncRequestNotUsableException.class)
    public void handleAsyncDisconnect(AsyncRequestNotUsableException ex, HttpServletRequest request) {
        log.debug("Client disconnected from async/SSE stream on {}", safeUri(request));
    }

    @ExceptionHandler({
            DataIntegrityViolationException.class,
            ObjectOptimisticLockingFailureException.class,
            OptimisticLockException.class
    })
    public ResponseEntity<?> handleConflict(
            Exception ex,
            HttpServletRequest request
    ) {
        Throwable root = getRootCause(ex);
        log.warn("Conflict on {}: {}", safeUri(request), root.getMessage());
        return jsonResponse(
                HttpStatus.CONFLICT,
                null,
                errorBody(409, "Request conflicts with current state", request)
        );
    }

    @ExceptionHandler({
            JpaSystemException.class,
            TransactionSystemException.class,
            DataAccessException.class
    })
    public ResponseEntity<?> handleDataAccess(
            Exception ex,
            HttpServletRequest request
    ) {
        String errorId = UUID.randomUUID().toString().substring(0, 8);
        Throwable root = getRootCause(ex);
        log.error(
                "Database access error [{}] on {} (root={}: {})",
                errorId,
                safeUri(request),
                root.getClass().getSimpleName(),
                root.getMessage(),
                ex
        );
        Map<String, Object> body = errorBody(500, "Database error", request);
        body.put("errorId", errorId);
        return jsonResponse(HttpStatus.INTERNAL_SERVER_ERROR, null, body);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<?> handleGeneric(
            Exception ex,
            HttpServletRequest request
    ) {
        String errorId = UUID.randomUUID().toString().substring(0, 8);
        log.error("Unhandled exception [{}] on {}", errorId, safeUri(request), ex);
        Map<String, Object> body = errorBody(500, "Internal server error", request);
        body.put("errorId", errorId);
        return jsonResponse(HttpStatus.INTERNAL_SERVER_ERROR, null, body);
    }

    private ResponseEntity<?> jsonResponse(
            HttpStatusCode status,
            HttpHeaders extraHeaders,
            Map<String, Object> body
    ) {
        HttpHeaders headers = new HttpHeaders();
        if (extraHeaders != null) {
            headers.putAll(extraHeaders);
        }
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setCacheControl(CacheControl.noStore().getHeaderValue());
        headers.set("X-Content-Type-Options", "nosniff");
        return ResponseEntity.status(status).headers(headers).body(body);
    }

    private Map<String, Object> errorBody(int status, String message, HttpServletRequest request) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("timestamp", Instant.now().toString());
        body.put("status", status);
        body.put("error", message);
        if (request != null) {
            body.put("path", request.getRequestURI());
        }
        return body;
    }

    private String safeUri(HttpServletRequest request) {
        return request != null ? request.getRequestURI() : "<unknown>";
    }

    private Throwable getRootCause(Throwable ex) {
        Throwable cur = ex;
        while (cur.getCause() != null && cur.getCause() != cur) {
            cur = cur.getCause();
        }
        return cur;
    }
}