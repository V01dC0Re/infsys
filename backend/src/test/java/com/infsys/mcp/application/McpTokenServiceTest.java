package com.infsys.mcp.application;

import com.infsys.common.application.ResourceNotFoundException;
import com.infsys.mcp.persistence.McpToken;
import com.infsys.mcp.persistence.McpTokenRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class McpTokenServiceTest {
    private static final long TUTOR_ID = 1L;

    @Mock private McpTokenRepository tokens;
    @Mock private McpToolCatalog catalog;

    private McpTokenService service;

    @BeforeEach
    void setUp() {
        service = new McpTokenService(tokens, catalog);
        org.mockito.Mockito.lenient().when(catalog.permissionNames())
                .thenReturn(List.of("list_students", "list_lessons", "create_lesson"));
    }

    @Test
    void createsTokenWithHashOnlyAndNormalizedAllowedTools() {
        when(tokens.saveAndFlush(any(McpToken.class))).thenAnswer(invocation -> {
            McpToken token = invocation.getArgument(0);
            ReflectionTestUtils.setField(token, "id", 7L);
            ReflectionTestUtils.setField(token, "createdAt", Instant.parse("2026-12-20T10:00:00Z"));
            return token;
        });

        var created = service.createToken(TUTOR_ID, "  Ноутбук  ",
                List.of("create_lesson", "list_students", "list_students"));

        assertThat(created.token()).startsWith("mcp_");
        assertThat(created.token().length()).isGreaterThan(30);
        assertThat(created.view().id()).isEqualTo(7L);
        assertThat(created.view().name()).isEqualTo("Ноутбук");
        assertThat(created.view().tokenPrefix()).isEqualTo(created.token().substring(0, 12));
        assertThat(created.view().allowedTools()).containsExactly("list_students", "create_lesson");
        assertThat(created.view().revoked()).isFalse();

        ArgumentCaptor<McpToken> saved = ArgumentCaptor.forClass(McpToken.class);
        verify(tokens).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getTokenHash())
                .isEqualTo(McpTokenService.hash(created.token()))
                .isNotEqualTo(created.token());
        assertThat(saved.getValue().getUserAccountId()).isEqualTo(TUTOR_ID);
        assertThat(saved.getValue().getAllowedTools()).isEqualTo("list_students,create_lesson");
        assertThat(saved.getValue().getCreatedAt()).isNotNull();
    }

    @Test
    void rejectsUnknownToolsAndBlankNames() {
        assertThatThrownBy(() -> service.createToken(TUTOR_ID, "Клиент", List.of("delete_everything")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("delete_everything");

        assertThatThrownBy(() -> service.createToken(TUTOR_ID, "   ", List.of("list_students")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("название");
    }

    @Test
    void updatesRevokesAndDeletesOwnedToken() {
        var existing = new McpToken(TUTOR_ID, "Старое имя", "hash", "mcp_abcdefgh",
                List.of("list_students"));
        ReflectionTestUtils.setField(existing, "id", 3L);
        when(tokens.findByIdAndUserAccountId(3L, TUTOR_ID)).thenReturn(Optional.of(existing));
        when(tokens.saveAndFlush(existing)).thenReturn(existing);

        var updated = service.updateToken(TUTOR_ID, 3L, "Новое имя",
                List.of("list_lessons", "list_students"), true);

        assertThat(updated.name()).isEqualTo("Новое имя");
        assertThat(updated.allowedTools()).containsExactly("list_students", "list_lessons");
        assertThat(updated.revoked()).isTrue();

        service.deleteToken(TUTOR_ID, 3L);
        verify(tokens).delete(existing);
    }

    @Test
    void doesNotTouchForeignOrMissingToken() {
        when(tokens.findByIdAndUserAccountId(99L, TUTOR_ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.updateToken(TUTOR_ID, 99L, "x", null, null))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.deleteToken(TUTOR_ID, 99L))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void authenticatesActiveTokenAndReturnsTutorContext() {
        var raw = "mcp_sometokenvalue";
        var token = new McpToken(TUTOR_ID, "Клиент", McpTokenService.hash(raw), "mcp_sometoke",
                List.of("list_students", "create_lesson"));
        ReflectionTestUtils.setField(token, "id", 5L);
        when(tokens.findByTokenHashAndRevokedFalse(McpTokenService.hash(raw)))
                .thenReturn(Optional.of(token));

        var context = service.authenticate(raw);

        assertThat(context).contains(new McpToolContext(
                TUTOR_ID, 5L, Set.of("list_students", "create_lesson")));
        assertThat(token.getLastUsedAt()).isNotNull();
    }

    @Test
    void rejectsBlankOrUnknownToken() {
        assertThat(service.authenticate(null)).isEmpty();
        assertThat(service.authenticate("   ")).isEmpty();
        when(tokens.findByTokenHashAndRevokedFalse(McpTokenService.hash("mcp_unknown")))
                .thenReturn(Optional.empty());
        assertThat(service.authenticate("mcp_unknown")).isEmpty();
    }
}
