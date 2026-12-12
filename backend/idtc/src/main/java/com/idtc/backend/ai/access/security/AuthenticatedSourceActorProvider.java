package com.idtc.backend.ai.access.security;

import com.idtc.backend.ai.access.model.SourceActor;
import com.idtc.backend.ai.access.model.SourceActorRole;
import com.idtc.backend.ai.access.port.SourceActorProvider;
import com.idtc.backend.auth.entity.User;
import com.idtc.backend.auth.repository.UserRepository;
import com.idtc.backend.shared.api.ApiException;
import com.idtc.backend.shared.util.SecurityContextUtil;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

@Component
public class AuthenticatedSourceActorProvider implements SourceActorProvider {

    private final UserRepository userRepository;

    public AuthenticatedSourceActorProvider(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    public SourceActor currentActor() {
        String email = SecurityContextUtil.getCurrentUserEmail();
        if (email == null || email.isBlank()) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "AUTH_REQUIRED", "Autenticacion requerida.");
        }
        User user = userRepository
            .findByEmailIgnoreCase(email)
            .orElseThrow(() ->
                new ApiException(
                    HttpStatus.UNAUTHORIZED,
                    "AUTH_USER_NOT_FOUND",
                    "No se encontro el usuario autenticado."
                )
            );
        return new SourceActor(
            user.getId(),
            user.getEmail(),
            user.getInstitution(),
            SourceActorRole.from(user.getRole().getName())
        );
    }
}
