package continuum.coordinator.dto;

public record LoginResponse(

        Long userId,
        String name,
        String email,
        String accessToken,
        String tokenType,
        long expiresIn

) {}