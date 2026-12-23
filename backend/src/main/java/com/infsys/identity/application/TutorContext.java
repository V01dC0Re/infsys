package com.infsys.identity.application;

import com.infsys.common.application.UnauthorizedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * Определяет преподавателя, от имени которого выполняется запрос.
 */
@Component
public class TutorContext {
    public long tutorId() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof TutorPrincipal principal) {
            return principal.id();
        }
        throw new UnauthorizedException("Требуется вход в аккаунт");
    }
}
