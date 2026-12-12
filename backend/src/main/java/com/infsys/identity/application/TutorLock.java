package com.infsys.identity.application;

import com.infsys.common.application.ResourceNotFoundException;
import com.infsys.identity.persistence.UserAccount;
import com.infsys.identity.persistence.UserAccountRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Пессимистичная блокировка строки преподавателя.
 *
 * <p>Все операции, которые читают «текущее» состояние (позиции тем, назначения
 * на уроки, пересечение уроков) и затем его меняют, должны сначала взять этот
 * замок. Только тогда два параллельных запроса одного преподавателя
 * сериализуются и не выбирают одинаковую позицию или слот.
 *
 * <p>Работает только внутри уже открытой транзакции: замок живёт до её конца.
 */
@Service
public class TutorLock {
    private final UserAccountRepository accounts;

    public TutorLock(UserAccountRepository accounts) {
        this.accounts = accounts;
    }

    @Transactional
    public UserAccount lock(long tutorId) {
        return accounts.findByIdForUpdate(tutorId)
                .orElseThrow(() -> new ResourceNotFoundException("Преподаватель не найден: " + tutorId));
    }
}
