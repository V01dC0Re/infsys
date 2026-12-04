package com.infsys.identity.application;

import com.infsys.identity.persistence.UserAccountRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Component;

/**
 * Определяет преподавателя, от имени которого выполняется запрос.
 * Пока API открыт, используется демо-учётная запись из конфигурации.
 * При включении JWT сюда придёт email из SecurityContext.
 */
@Component
public class TutorContext {
    private final UserAccountRepository accounts;
    private final String demoEmail;

    public TutorContext(UserAccountRepository accounts,
                        @Value("${app.demo-tutor-email:demo@example.test}") String demoEmail) {
        this.accounts = accounts;
        this.demoEmail = demoEmail;
    }

    public long tutorId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        String email = authentication != null && authentication.getPrincipal() instanceof UserDetails user
                ? user.getUsername()
                : demoEmail;
        return accounts.findByEmail(email)
                .orElseThrow(() -> new IllegalStateException("Учётная запись не найдена: " + email))
                .getId();
    }
}