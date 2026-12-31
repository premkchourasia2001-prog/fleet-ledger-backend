package com.fleetledger.controller;

import com.fleetledger.security.AuthenticatedUser;
import com.fleetledger.service.FileStorageService;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

@RestController
@RequestMapping("/api/media")
public class MediaController {

    private static final Set<String> ALLOWED_FOLDERS =
            Set.of("drivers", "vehicles", "receipts", "ocr", "profiles");
    private static final Pattern SAFE_FILENAME =
            Pattern.compile("^[a-fA-F0-9-]{36}\\.(jpg|png|webp|pdf)$", Pattern.CASE_INSENSITIVE);
    private static final Set<String> INLINE_TYPES = Set.of(
            MediaType.IMAGE_JPEG_VALUE,
            MediaType.IMAGE_PNG_VALUE,
            "image/webp",
            MediaType.APPLICATION_PDF_VALUE
    );

    private final FileStorageService fileStorageService;

    public MediaController(FileStorageService fileStorageService) {
        this.fileStorageService = fileStorageService;
    }

    @DeleteMapping("/{folder}/{filename:.+}")
    public ResponseEntity<Void> deleteFile(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable String folder,
            @PathVariable String filename
    ) {
        if (principal == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        String cleanFolder = normalizeFolder(folder);
        String cleanFilename = normalizeFilename(filename);

        fileStorageService.deleteAsset(principal, cleanFolder, cleanFilename);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{folder}/{filename:.+}")
    public ResponseEntity<Resource> serveFile(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @PathVariable String folder,
            @PathVariable String filename,
            @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch
    ) {
        if (principal == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        String cleanFolder = normalizeFolder(folder);
        String cleanFilename = normalizeFilename(filename);

        Resource resource = fileStorageService.loadAsResourceForUser(principal, cleanFolder, cleanFilename);
        if (resource == null || !resource.exists() || !resource.isReadable()) {
            return ResponseEntity.notFound().build();
        }

        long contentLength = -1L;
        long lastModified = -1L;
        try {
            contentLength = resource.contentLength();
            lastModified = resource.lastModified();
        } catch (IOException ignored) {
            // Non-file resources may not expose length/lastModified
        }

        String etag = buildEtag(cleanFolder, cleanFilename, contentLength, lastModified);
        if (ifNoneMatch != null && ifNoneMatch.equals(etag)) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED)
                    .eTag(etag)
                    .cacheControl(fileStorageService.mediaCacheControl())
                    .build();
        }

        MediaType mediaType = MediaTypeFactory.getMediaType(resource)
                .orElse(MediaType.APPLICATION_OCTET_STREAM);
        String mime = mediaType.toString().toLowerCase(Locale.ROOT);
        String safeName = sanitizeDispositionFilename(cleanFilename);

        ContentDisposition disposition = INLINE_TYPES.contains(mime)
                ? ContentDisposition.inline().filename(safeName, StandardCharsets.UTF_8).build()
                : ContentDisposition.attachment().filename(safeName, StandardCharsets.UTF_8).build();

        ResponseEntity.BodyBuilder builder = ResponseEntity.ok()
                .contentType(mediaType)
                .eTag(etag)
                .cacheControl(fileStorageService.mediaCacheControl())
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header("X-Content-Type-Options", "nosniff");

        if (contentLength >= 0) {
            builder.contentLength(contentLength);
        }
        if (lastModified > 0) {
            builder.lastModified(lastModified);
        }

        return builder.body(resource);
    }

    @ExceptionHandler({AccessDeniedException.class, SecurityException.class})
    public ResponseEntity<?> handleForbidden(Exception ex) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Map.of("error", "Access denied"));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<?> handleBadRequest(IllegalArgumentException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(Map.of("error", ex.getMessage() != null ? ex.getMessage() : "Invalid media path"));
    }

    private String normalizeFolder(String folder) {
        if (folder == null) {
            throw new IllegalArgumentException("Invalid media folder");
        }
        String clean = folder.trim().toLowerCase(Locale.ROOT);
        if (!ALLOWED_FOLDERS.contains(clean)) {
            throw new IllegalArgumentException("Invalid media folder");
        }
        return clean;
    }

    private String normalizeFilename(String filename) {
        if (filename == null || filename.indexOf('\0') >= 0 || filename.contains("..") || filename.contains("/")) {
            throw new IllegalArgumentException("Invalid media filename");
        }
        String clean = filename.trim().toLowerCase(Locale.ROOT);
        if (!SAFE_FILENAME.matcher(clean).matches()) {
            throw new IllegalArgumentException("Invalid media filename");
        }
        return clean;
    }

    private String buildEtag(String folder, String filename, long contentLength, long lastModified) {
        return "\"media-" + Integer.toHexString((folder + "/" + filename + ":" + contentLength + ":" + lastModified).hashCode()) + "\"";
    }

    private String sanitizeDispositionFilename(String filename) {
        return filename.replaceAll("[\\r\\n\"\\\\]", "_");
    }
}