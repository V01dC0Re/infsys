package com.infsys.mcp.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface McpTokenRepository extends JpaRepository<McpToken, Long> {
    List<McpToken> findByUserAccountIdOrderByCreatedAtDescIdDesc(long userAccountId);

    Optional<McpToken> findByIdAndUserAccountId(long id, long userAccountId);

    Optional<McpToken> findByTokenHashAndRevokedFalse(String tokenHash);
}
