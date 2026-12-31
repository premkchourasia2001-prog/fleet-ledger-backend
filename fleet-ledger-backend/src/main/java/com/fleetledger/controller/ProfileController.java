package com.fleetledger.controller;

import com.fleetledger.model.Role;
import com.fleetledger.model.User;
import com.fleetledger.repository.UserRepository;
import com.fleetledger.security.AuthenticatedUser;
import com.fleetledger.service.FileStorageService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

@RestController
@RequestMapping("/api/profile")
@RequiredArgsConstructor
public class ProfileController {

    private final UserRepository userRepository;
    private final FileStorageService fileStorageService;

    public record UpdateProfileRequest(String name, String phone) {}

    public record UserProfileResponse(
            Long id,
            String name,
            String email,
            String phone,
            Role role,
            Long ownerId,
            String photoUrl,
            boolean active
    ) {
        static UserProfileResponse from(User u) {
            return new UserProfileResponse(
                    u.getId(), u.getName(), u.getEmail(), u.getPhone(),
                    u.getRole(), u.getOwnerId(), u.getPhotoUrl(), u.isActive()
            );
        }
    }

    @GetMapping
    public UserProfileResponse getMyProfile(@AuthenticationPrincipal AuthenticatedUser principal) {
        return UserProfileResponse.from(loadCurrentUser(principal));
    }

    @RequestMapping(method = {RequestMethod.PUT, RequestMethod.PATCH})
    @Transactional
    public UserProfileResponse updateMyProfile(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @RequestBody UpdateProfileRequest req
    ) {
        if (req == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Profile payload is required");
        }
        User user = loadCurrentUser(principal);
        if (req.name() != null && !req.name().isBlank()) {
            user.setName(req.name().trim());
        }
        if (req.phone() != null) {
            String trimmedPhone = req.phone().trim();
            user.setPhone(trimmedPhone.isEmpty() ? null : trimmedPhone);
        }
        return UserProfileResponse.from(userRepository.save(user));
    }

    @PostMapping(value = "/photo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Transactional
    public ResponseEntity<?> uploadPhoto(
            @AuthenticationPrincipal AuthenticatedUser principal,
            @RequestParam("file") MultipartFile file
    ) {
        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Photo file is required");
        }
        User user = loadCurrentUser(principal);
        String folder = (user.getRole() == Role.DRIVER) ? "drivers" : "vehicles";
        Long targetDriverId = (user.getRole() == Role.DRIVER) ? user.getId() : null;

        String previousUrl = user.getPhotoUrl();
        String url = fileStorageService.storePhotoForUser(file, folder, principal, targetDriverId);
        user.setPhotoUrl(url);
        userRepository.save(user);

        if (previousUrl != null && !previousUrl.isBlank() && !previousUrl.equals(url)) {
            fileStorageService.deleteByUrl(previousUrl);
        }

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(Map.of("photoUrl", url));
    }

    @DeleteMapping("/photo")
    @Transactional
    public ResponseEntity<Void> deletePhoto(@AuthenticationPrincipal AuthenticatedUser principal) {
        User user = loadCurrentUser(principal);
        String previousUrl = user.getPhotoUrl();
        user.setPhotoUrl(null);
        userRepository.save(user);
        if (previousUrl != null && !previousUrl.isBlank()) {
            fileStorageService.deleteByUrl(previousUrl);
        }
        return ResponseEntity.noContent().build();
    }

    private User loadCurrentUser(AuthenticatedUser principal) {
        if (principal == null || principal.userId() == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Unauthorized");
        }
        return userRepository.findById(principal.userId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found"));
    }
}