package com.github.galpiii.galpi.global.persistence;

import com.github.galpiii.galpi.domain.user.entity.User;
import com.github.galpiii.galpi.domain.user.repository.UserRepository;
import com.github.galpiii.galpi.support.IntegrationTestSupport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * id를 시퀀스로 미리 받도록 바꾼 뒤의 안전장치.
 *
 * <p>배포 중에는 예전 버전 앱이 컬럼 DEFAULT(IDENTITY)로 행을 넣는 동안 새 버전이 시퀀스에서
 * 50개씩 받아 쓴다. 둘이 같은 시퀀스를 쓰지 않거나 증가값이 어긋나면 id가 겹쳐 insert가 실패한다.
 */
@DisplayName("엔티티 id 시퀀스 — 실제 Postgres")
class IdSequenceIntegrationTest extends IntegrationTestSupport {

    private static final AtomicLong GITHUB_ID = new AtomicLong(9_100_000);

    @Autowired
    private UserRepository userRepository;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    private User newUser() {
        long githubId = GITHUB_ID.incrementAndGet();
        return User.ofGithub(githubId, "u" + githubId, null, null, null);
    }

    private long insertWithColumnDefault() {
        long githubId = GITHUB_ID.incrementAndGet();
        return jdbcTemplate.queryForObject("""
                INSERT INTO users (github_id, login, connected_at, created_at)
                VALUES (?, ?, now(), now())
                RETURNING id
                """, Long.class, githubId, "u" + githubId);
    }

    @Test
    @DisplayName("엔티티 테이블의 IDENTITY 시퀀스는 모두 50씩 증가한다")
    void identitySequencesIncrementByFifty() {
        List<Map<String, Object>> sequences = jdbcTemplate.queryForList("""
                SELECT c.table_name, s.increment_by
                FROM information_schema.columns c
                JOIN pg_sequences s
                  ON s.schemaname = c.table_schema
                 AND s.sequencename = c.table_name || '_id_seq'
                WHERE c.table_schema = 'public' AND c.column_name = 'id' AND c.is_identity = 'YES'
                  AND c.table_name NOT LIKE 'feature\\_match\\_current\\_%'
                """);

        assertThat(sequences).hasSize(27);
        assertThat(sequences).allSatisfy(row -> assertThat(row.get("increment_by")).isEqualTo(50L));
    }

    @Test
    @DisplayName("컬럼 DEFAULT로 넣은 행과 JPA로 저장한 행의 id가 겹치지 않는다")
    void defaultInsertAndJpaSaveNeverCollide() {
        List<Long> ids = new ArrayList<>();

        // DEFAULT 먼저, JPA 나중 → 다시 DEFAULT → JPA 여러 건 → DEFAULT
        ids.add(insertWithColumnDefault());
        ids.add(userRepository.save(newUser()).getId());
        ids.add(insertWithColumnDefault());
        userRepository.saveAll(IntStream.range(0, 60).mapToObj(i -> newUser()).toList())
                .forEach(user -> ids.add(user.getId()));
        ids.add(insertWithColumnDefault());
        ids.add(userRepository.save(newUser()).getId());

        assertThat(ids).allSatisfy(id -> assertThat(id).isPositive());
        assertThat(ids).doesNotHaveDuplicates();
        assertThat(jdbcTemplate.queryForObject("SELECT count(*) FROM users", Long.class))
                .isEqualTo(ids.size());
    }
}
