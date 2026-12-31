package com.fleetledger.security;

import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.Iterator;
import java.util.Locale;
import java.util.Set;

@Service
public class UploadValidationService {

    private static final long MAX_MEDIA_BYTES = 5L * 1024 * 1024; // 5 MB for profile/vehicle photos
    private static final long MAX_OCR_BYTES = 10L * 1024 * 1024; // 10 MB for receipts/PDFs

    // Guard against image decompression bombs (e.g., 1x1 pixel zip/PNG/WebP expanding to huge bitmaps)
    private static final int MAX_IMAGE_DIMENSION = 10_000;
    private static final long MAX_IMAGE_PIXELS = 40_000_000L;

    private static final byte[] JPEG_MAGIC = new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
    private static final byte[] PNG_MAGIC = new byte[]{
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    };
    private static final byte[] PDF_MAGIC = new byte[]{0x25, 0x50, 0x44, 0x46}; // %PDF
    private static final byte[] RIFF_MAGIC = new byte[]{0x52, 0x49, 0x46, 0x46}; // RIFF
    private static final byte[] WEBP_MAGIC = new byte[]{0x57, 0x45, 0x42, 0x50}; // WEBP

    private static final Set<String> MEDIA_TYPES = Set.of("image/jpeg", "image/png", "image/webp");
    private static final Set<String> OCR_TYPES = Set.of("image/jpeg", "image/png", "image/webp", "application/pdf");

    public record ValidatedUpload(
            String detectedMimeType,
            String extension,
            String safeOriginalName,
            long sizeBytes
    ) {}

    public ValidatedUpload validateMedia(MultipartFile file) {
        return validate(file, MAX_MEDIA_BYTES, MEDIA_TYPES);
    }

    public ValidatedUpload validateOcrDocument(MultipartFile file) {
        return validate(file, MAX_OCR_BYTES, OCR_TYPES);
    }

    private ValidatedUpload validate(MultipartFile file, long maxBytes, Set<String> allowedTypes) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Uploaded file is empty");
        }
        long size = file.getSize();
        if (size <= 0 || size > maxBytes) {
            throw new IllegalArgumentException("Uploaded file exceeds maximum allowed size");
        }

        String safeName = sanitizeFilename(file.getOriginalFilename());
        byte[] header = readHeader(file, 16);
        String detected = detectMimeType(header);

        if (detected == null || !allowedTypes.contains(detected)) {
            throw new IllegalArgumentException("Unsupported or forged file signature");
        }

        String declared = normalizeMime(file.getContentType());
        if (declared != null && !declared.equals("application/octet-stream")) {
            if (!allowedTypes.contains(declared)) {
                throw new IllegalArgumentException("Declared Content-Type is not allowed");
            }
            if (!declared.equals(detected)) {
                throw new IllegalArgumentException("Declared Content-Type does not match file content");
            }
        }

        if ("application/pdf".equals(detected)) {
            verifyPdfStructure(file, header);
        } else {
            verifyImageDimensionsAndHeader(file, detected, header);
        }

        String extension = switch (detected) {
            case "image/jpeg" -> "jpg";
            case "image/png" -> "png";
            case "image/webp" -> "webp";
            case "application/pdf" -> "pdf";
            default -> throw new IllegalArgumentException("Unsupported file type");
        };

        return new ValidatedUpload(detected, extension, safeName, size);
    }

    private byte[] readHeader(MultipartFile file, int maxLen) {
        try (InputStream in = file.getInputStream()) {
            byte[] buf = new byte[maxLen];
            int total = 0;
            while (total < maxLen) {
                int read = in.read(buf, total, maxLen - total);
                if (read < 0) {
                    break;
                }
                total += read;
            }
            return Arrays.copyOf(buf, total);
        } catch (IOException ex) {
            throw new IllegalArgumentException("Unable to read uploaded file");
        }
    }

    private String detectMimeType(byte[] header) {
        if (startsWith(header, JPEG_MAGIC)) {
            return "image/jpeg";
        }
        if (startsWith(header, PNG_MAGIC)) {
            return "image/png";
        }
        if (header.length >= 12
                && startsWith(header, RIFF_MAGIC)
                && matchesAt(header, WEBP_MAGIC, 8)) {
            return "image/webp";
        }
        if (startsWith(header, PDF_MAGIC)) {
            return "application/pdf";
        }
        return null;
    }

    private void verifyImageDimensionsAndHeader(MultipartFile file, String detectedMime, byte[] header) {
        if ("image/webp".equals(detectedMime)) {
            verifyWebpChunk(header);
            return;
        }

        try (InputStream in = file.getInputStream();
             ImageInputStream iis = ImageIO.createImageInputStream(in)) {
            if (iis == null) {
                throw new IllegalArgumentException("Corrupted or invalid image content");
            }
            Iterator<ImageReader> readers = ImageIO.getImageReadersByMIMEType(detectedMime);
            if (!readers.hasNext()) {
                // Fallback to ImageIO.read only if no MIME reader is registered
                if (ImageIO.read(file.getInputStream()) == null) {
                    throw new IllegalArgumentException("Corrupted or invalid image content");
                }
                return;
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(iis, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if (width <= 0 || height <= 0
                        || width > MAX_IMAGE_DIMENSION
                        || height > MAX_IMAGE_DIMENSION
                        || ((long) width * (long) height) > MAX_IMAGE_PIXELS) {
                    throw new IllegalArgumentException("Image dimensions exceed allowed limits");
                }
            } finally {
                reader.dispose();
            }
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new IllegalArgumentException("Failed to inspect uploaded image");
        }
    }

    private void verifyWebpChunk(byte[] header) {
        if (header.length < 16) {
            throw new IllegalArgumentException("Truncated WebP header");
        }
        String chunk = new String(header, 12, 4, StandardCharsets.US_ASCII);
        if (!chunk.equals("VP8 ") && !chunk.equals("VP8L") && !chunk.equals("VP8X")) {
            throw new IllegalArgumentException("Invalid WebP bitstream chunk");
        }
    }

    private void verifyPdfStructure(MultipartFile file, byte[] header) {
        String prefix = new String(header, 0, Math.min(header.length, 8), StandardCharsets.US_ASCII);
        if (!prefix.startsWith("%PDF-")) {
            throw new IllegalArgumentException("Invalid PDF header");
        }
        try (InputStream in = file.getInputStream()) {
            byte[] all = in.readAllBytes();
            String tail = new String(
                    all,
                    Math.max(0, all.length - 1024),
                    Math.min(all.length, 1024),
                    StandardCharsets.ISO_8859_1
            );
            if (!tail.contains("%%EOF")) {
                throw new IllegalArgumentException("Truncated or invalid PDF structure");
            }
        } catch (IOException ex) {
            throw new IllegalArgumentException("Failed to validate PDF document");
        }
    }

    private String sanitizeFilename(String rawName) {
        if (rawName == null || rawName.isBlank()) {
            return "upload";
        }
        if (rawName.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("Invalid filename");
        }
        String normalized = rawName.replace('\\', '/');
        Path fileNamePath = Paths.get(normalized).getFileName();
        String base = (fileNamePath == null) ? "upload" : fileNamePath.toString();
        String cleaned = base.replaceAll("[^A-Za-z0-9._-]", "_");
        if (cleaned.isBlank() || cleaned.equals(".") || cleaned.equals("..")) {
            return "upload";
        }
        return cleaned.length() > 120 ? cleaned.substring(cleaned.length() - 120) : cleaned;
    }

    private String normalizeMime(String contentType) {
        if (contentType == null || contentType.isBlank()) {
            return null;
        }
        int semicolon = contentType.indexOf(';');
        String base = (semicolon >= 0 ? contentType.substring(0, semicolon) : contentType).trim();
        return base.toLowerCase(Locale.ROOT);
    }

    private boolean startsWith(byte[] data, byte[] prefix) {
        return matchesAt(data, prefix, 0);
    }

    private boolean matchesAt(byte[] data, byte[] prefix, int offset) {
        if (data.length < offset + prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (data[offset + i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }
}