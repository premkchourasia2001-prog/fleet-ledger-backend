package com.fleetledger.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.net.MalformedURLException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Set;
import java.util.UUID;

@Service
public class FileStorageService {

    private static final Set<String> ALLOWED_FOLDERS = Set.of("drivers", "vehicles", "receipts");
    private final Path rootLocation;

    public FileStorageService(@Value("${app.storage.upload-dir:uploads}") String uploadDir) {
        this.rootLocation = Paths.get(uploadDir).toAbsolutePath().normalize();
        try {
            Files.createDirectories(this.rootLocation);
        } catch (IOException e) {
            throw new RuntimeException("Could not initialize upload directory", e);
        }
    }

    public String storePhoto(MultipartFile file, String subFolder) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Uploaded file is empty");
        }
        if (!ALLOWED_FOLDERS.contains(subFolder)) {
            throw new IllegalArgumentException("Invalid upload folder");
        }
        String original = file.getOriginalFilename() != null ? file.getOriginalFilename() : "file";
        String sanitized = original.replaceAll("[^a-zA-Z0-9._-]", "_");
        String filename = UUID.randomUUID() + "_" + sanitized;

        try {
            Path folderPath = rootLocation.resolve(subFolder).normalize();
            Path destination = folderPath.resolve(filename).normalize();
            if (!destination.startsWith(rootLocation)) {
                throw new IllegalArgumentException("Invalid file path");
            }
            Files.createDirectories(folderPath);
            Files.copy(file.getInputStream(), destination, StandardCopyOption.REPLACE_EXISTING);
            return "/api/media/" + subFolder + "/" + filename;
        } catch (IOException e) {
            throw new RuntimeException("Failed to store file", e);
        }
    }

    public Resource loadAsResource(String subFolder, String filename) {
        if (!ALLOWED_FOLDERS.contains(subFolder)) {
            throw new IllegalArgumentException("Invalid folder");
        }
        try {
            Path file = rootLocation.resolve(subFolder).resolve(filename).normalize();
            if (!file.startsWith(rootLocation) || !Files.exists(file)) {
                throw new IllegalArgumentException("File not found");
            }
            return new UrlResource(file.toUri());
        } catch (MalformedURLException e) {
            throw new IllegalArgumentException("File not found");
        }
    }
}
