package com.fleetledger.service;

import com.fleetledger.model.MediaAsset;
import com.fleetledger.model.Role;
import com.fleetledger.repository.MediaAssetRepository;
import com.fleetledger.security.AuthenticatedUser;
import com.fleetledger.security.UploadValidationService;
import com.fleetledger.security.UploadValidationService.ValidatedUpload;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.http.CacheControl;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.MalformedURLException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Slf4j
@Service
public class FileStorageService {

    private static final int IO_BUFFER_BYTES = 65_536;
    private static final long ASSET_CACHE_TTL_MS = 30_000L;
    private static final int MAX_CACHED_ASSETS = 4_096;

    private static final Set<String> ALLOWED_FOLDERS = Set.of("drivers", "vehicles", "receipts", "ocr");
    private static final Pattern SAFE_FILENAME = Pattern.compile("^[a-fA-F0-9-]{36}\\.(jpg|png|webp|pdf)$");
    private static final Pattern MEDIA_URL_PATTERN = Pattern.compile(
            "^(?:/api/media|/?uploads)/([a-zA-Z0-9_-]+)/([a-fA-F0-9-]{36}\\.(?:jpg|png|webp|pdf))$"
    );

    private final Path rootLocation;
    private final Map<String, Path> initializedFolders = new ConcurrentHashMap<>();
    private final Map<String, CachedAsset> assetCache = new ConcurrentHashMap<>();
    private final UploadValidationService uploadValidationService;
    private final MediaAssetRepository mediaAssetRepository;

    private record CachedAsset(MediaAsset asset, long expiresAtMs) {}

    public FileStorageService(
            @Value("${app.storage.upload-dir:uploads}") String uploadDir,
            UploadValidationService uploadValidationService,
            MediaAssetRepository mediaAssetRepository
    ) {
        this.uploadValidationService = uploadValidationService;
        this.mediaAssetRepository = mediaAssetRepository;
        this.rootLocation = Paths.get(uploadDir).toAbsolutePath().normalize();
        try {
            Files.createDirectories(this.rootLocation);
            for (String folder : ALLOWED_FOLDERS) {
                ensureFolderReady(folder);
            }
        } catch (IOException e) {
            throw new IllegalStateException("Could not initialize upload directory", e);
        }
    }

    public CacheControl mediaCacheControl() {
        return CacheControl.maxAge(Duration.ofHours(1)).cachePrivate().immutable();
    }

    @Transactional
    public String storePhoto(MultipartFile file, String subFolder) {
        return storePhotoInternal(file, subFolder, null, null, null);
    }

    @Transactional
    public String storePhotoForUser(
            MultipartFile file,
            String subFolder,
            AuthenticatedUser principal,
            Long targetDriverId
    ) {
        requirePrincipal(principal);
        Long ownerId = (principal.role() == Role.DRIVER)
                ? principal.ownerId()
                : (principal.ownerId() != null ? principal.ownerId() : principal.id());
        Long driverId = (principal.role() == Role.DRIVER) ? principal.id() : targetDriverId;
        return storePhotoInternal(file, subFolder, ownerId, driverId, principal.id());
    }

    private String storePhotoInternal(
            MultipartFile file,
            String subFolder,
            Long ownerId,
            Long driverId,
            Long uploadedByUserId
    ) {
        String cleanFolder = validateFolder(subFolder);
        ValidatedUpload validated = "ocr".equals(cleanFolder)
                ? uploadValidationService.validateOcrDocument(file)
                : uploadValidationService.validateMedia(file);

        String filename = UUID.randomUUID() + "." + validated.extension().toLowerCase(Locale.ROOT);
        Path folderPath = ensureFolderReady(cleanFolder);
        Path destination = resolveFilePath(folderPath, filename);

        try {
            if (Files.isSymbolicLink(destination)) {
                throw new SecurityException("Symbolic links are not permitted in upload directory");
            }

            try (InputStream rawIn = file.getInputStream();
                 BufferedInputStream in = new BufferedInputStream(rawIn, IO_BUFFER_BYTES);
                 OutputStream rawOut = Files.newOutputStream(destination);
                 BufferedOutputStream out = new BufferedOutputStream(rawOut, IO_BUFFER_BYTES)) {
                in.transferTo(out);
            }

            if (uploadedByUserId != null) {
                MediaAsset asset = MediaAsset.builder()
                        .folder(cleanFolder)
                        .filename(filename)
                        .contentType(validated.detectedMimeType())
                        .sizeBytes(validated.sizeBytes())
                        .ownerId(ownerId)
                        .driverId(driverId)
                        .uploadedByUserId(uploadedByUserId)
                        .build();
                MediaAsset saved = mediaAssetRepository.save(asset);
                putCachedAsset(cleanFolder, filename, saved);
            }

            return "/api/media/" + cleanFolder + "/" + filename;
        } catch (RuntimeException | IOException e) {
            try {
                Files.deleteIfExists(destination);
            } catch (IOException cleanupEx) {
                log.warn("Failed to clean up partial upload {}", destination, cleanupEx);
            }
            if (e instanceof RuntimeException re) {
                throw re;
            }
            log.error("Failed storing file in folder {}", cleanFolder, e);
            throw new IllegalStateException("Failed to store file", e);
        }
    }

    public Resource loadAsResource(String subFolder, String filename) {
        String cleanFolder = validateFolder(subFolder);
        String cleanFilename = validateFilename(filename);
        Path folderPath = ensureFolderReady(cleanFolder);
        Path file = resolveFilePath(folderPath, cleanFilename);

        if (!Files.exists(file) || !Files.isRegularFile(file) || Files.isSymbolicLink(file)) {
            throw new IllegalArgumentException("File not found");
        }
        try {
            return new UrlResource(file.toUri());
        } catch (MalformedURLException e) {
            throw new IllegalArgumentException("File not found");
        }
    }

    public Resource loadAsResourceForUser(AuthenticatedUser principal, String subFolder, String filename) {
        requirePrincipal(principal);
        String cleanFolder = validateFolder(subFolder);
        String cleanFilename = validateFilename(filename);

        MediaAsset asset = getAssetCachedOrDb(cleanFolder, cleanFilename);
        if (asset == null || !canAccess(principal, asset)) {
            throw new AccessDeniedException("Not authorized to access this media resource");
        }
        return loadAsResource(cleanFolder, cleanFilename);
    }

    @Transactional
    public void deleteAsset(AuthenticatedUser principal, String subFolder, String filename) {
        requirePrincipal(principal);
        String cleanFolder = validateFolder(subFolder);
        String cleanFilename = validateFilename(filename);

        MediaAsset asset = mediaAssetRepository.findByFolderAndFilename(cleanFolder, cleanFilename)
                .orElseThrow(() -> new AccessDeniedException("Not authorized to delete this media resource"));

        if (!canAccess(principal, asset)) {
            throw new AccessDeniedException("Not authorized to delete this media resource");
        }

        deleteInternal(cleanFolder, cleanFilename, asset, true);
    }

    @Transactional
    public void deleteByUrl(String fileUrl) {
        if (fileUrl == null || fileUrl.isBlank()) {
            return;
        }
        String cleanUrl = fileUrl.trim();
        int qIdx = cleanUrl.indexOf('?');
        if (qIdx >= 0) {
            cleanUrl = cleanUrl.substring(0, qIdx);
        }

        Matcher matcher = MEDIA_URL_PATTERN.matcher(cleanUrl);
        if (!matcher.matches()) {
            log.warn("Skipping delete for unrecognized media URL: {}", fileUrl);
            return;
        }

        String folder = matcher.group(1);
        String filename = matcher.group(2);
        if (!ALLOWED_FOLDERS.contains(folder) || !SAFE_FILENAME.matcher(filename).matches()) {
            log.warn("Skipping delete for disallowed folder/filename in URL: {}", fileUrl);
            return;
        }

        MediaAsset asset = mediaAssetRepository.findByFolderAndFilename(folder, filename).orElse(null);
        deleteInternal(folder, filename, asset, false);
    }

    private void deleteInternal(String cleanFolder, String cleanFilename, MediaAsset asset, boolean throwOnIoError) {
        Path folderPath = ensureFolderReady(cleanFolder);
        Path file = resolveFilePath(folderPath, cleanFilename);
        if (Files.isSymbolicLink(file)) {
            throw new SecurityException("Symbolic links are not permitted in upload directory");
        }

        evictCachedAsset(cleanFolder, cleanFilename);

        if (asset != null) {
            mediaAssetRepository.delete(asset);
            mediaAssetRepository.flush();
        }

        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            log.error("Failed removing stored media file {}", file, e);
            if (throwOnIoError) {
                throw new IllegalStateException("Failed to delete stored media file", e);
            }
        }
    }

    private MediaAsset getAssetCachedOrDb(String folder, String filename) {
        String key = assetCacheKey(folder, filename);
        long now = System.currentTimeMillis();
        CachedAsset cached = assetCache.get(key);
        if (cached != null && cached.expiresAtMs > now) {
            return cached.asset;
        }
        MediaAsset asset = mediaAssetRepository.findByFolderAndFilename(folder, filename).orElse(null);
        if (asset != null) {
            putCachedAsset(folder, filename, asset);
        } else {
            assetCache.remove(key);
        }
        return asset;
    }

    private void putCachedAsset(String folder, String filename, MediaAsset asset) {
        if (assetCache.size() >= MAX_CACHED_ASSETS) {
            long now = System.currentTimeMillis();
            assetCache.entrySet().removeIf(e -> e.getValue().expiresAtMs <= now);
            if (assetCache.size() >= MAX_CACHED_ASSETS) {
                assetCache.clear();
            }
        }
        assetCache.put(
                assetCacheKey(folder, filename),
                new CachedAsset(asset, System.currentTimeMillis() + ASSET_CACHE_TTL_MS)
        );
    }

    private void evictCachedAsset(String folder, String filename) {
        assetCache.remove(assetCacheKey(folder, filename));
    }

    private static String assetCacheKey(String folder, String filename) {
        return folder + "/" + filename;
    }

    private boolean canAccess(AuthenticatedUser principal, MediaAsset asset) {
        Role role = principal.role();
        if (role == Role.SUPER_OWNER) {
            return true;
        }
        if (role == Role.OWNER) {
            Long tenantOwnerId = principal.ownerId() != null ? principal.ownerId() : principal.id();
            return asset.getOwnerId() != null && Objects.equals(tenantOwnerId, asset.getOwnerId());
        }
        if (role == Role.DRIVER) {
            return Objects.equals(principal.id(), asset.getDriverId())
                    || Objects.equals(principal.id(), asset.getUploadedByUserId());
        }
        return false;
    }

    private String validateFolder(String subFolder) {
        if (subFolder == null || !ALLOWED_FOLDERS.contains(subFolder)) {
            throw new IllegalArgumentException("Invalid upload folder");
        }
        return subFolder;
    }

    private String validateFilename(String filename) {
        if (filename == null || filename.indexOf('\0') >= 0 || !SAFE_FILENAME.matcher(filename).matches()) {
            throw new IllegalArgumentException("Invalid filename");
        }
        return filename;
    }

    private Path ensureFolderReady(String subFolder) {
        return initializedFolders.computeIfAbsent(subFolder, key -> {
            Path folderPath = rootLocation.resolve(key).normalize();
            if (!folderPath.startsWith(rootLocation) || folderPath.equals(rootLocation)) {
                throw new IllegalArgumentException("Invalid folder path");
            }
            try {
                Files.createDirectories(folderPath);
                if (Files.isSymbolicLink(folderPath)) {
                    throw new SecurityException("Symbolic links are not permitted in upload directory");
                }
                return folderPath;
            } catch (IOException e) {
                throw new IllegalStateException("Could not initialize upload folder " + key, e);
            }
        });
    }

    private Path resolveFilePath(Path folderPath, String filename) {
        Path filePath = folderPath.resolve(filename).normalize();
        if (!Objects.equals(filePath.getParent(), folderPath)) {
            throw new IllegalArgumentException("Invalid file path");
        }
        return filePath;
    }

    private void requirePrincipal(AuthenticatedUser principal) {
        if (principal == null || principal.id() == null || principal.role() == null) {
            throw new AccessDeniedException("Authentication required");
        }
    }
}