package continuum.coordinator.controller;

import continuum.coordinator.dto.RegisterResponse;
import continuum.coordinator.entity.User;
import continuum.coordinator.repository.UserRepository;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api")
public class UserController {

    private final UserRepository userRepository;

    public UserController(UserRepository userRepository) {

        this.userRepository = userRepository;
    }

    @GetMapping("/me")
    public RegisterResponse getCurrentUser(
            @AuthenticationPrincipal Jwt jwt) {

        Long userId = Long.valueOf(jwt.getSubject());

        User user = userRepository.findById(userId)
                .orElseThrow(() ->
                        new ResponseStatusException(
                                HttpStatus.UNAUTHORIZED,
                                "User no longer exists"
                        )
                );

        return new RegisterResponse(
                user.getId(),
                user.getName(),
                user.getEmail(),
                user.getStorageQuota(),
                user.getStorageUsed(),
                user.getCreatedAt(),
                "Profile retrieved successfully"
        );
    }
}