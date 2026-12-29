package com.github.galpiii.galpi.domain.featurematch;

import com.github.galpiii.galpi.domain.collection.repository.PullRequestCommitRepository;
import com.github.galpiii.galpi.domain.collection.repository.PullRequestFileRepository;
import com.github.galpiii.galpi.domain.collection.repository.PullRequestRepository;
import com.github.galpiii.galpi.domain.github.entity.GithubRepository;
import com.github.galpiii.galpi.domain.github.repository.GithubRepositoryRepository;
import com.github.galpiii.galpi.domain.project.entity.Project;
import com.github.galpiii.galpi.domain.project.repository.ProjectRepository;
import com.github.galpiii.galpi.domain.pullrequest.PullRequestFixture;
import com.github.galpiii.galpi.domain.pullrequest.entity.PullRequestAnalysis;
import com.github.galpiii.galpi.domain.pullrequest.repository.PullRequestAnalysisRepository;
import com.github.galpiii.galpi.domain.user.entity.User;
import com.github.galpiii.galpi.domain.user.repository.UserRepository;
import com.github.galpiii.galpi.support.IntegrationTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("PR 입력 버전 트리거")
class PullRequestInputVersionTriggerTest extends IntegrationTestSupport {

    @Autowired
    UserRepository users;
    @Autowired
    ProjectRepository projects;
    @Autowired
    GithubRepositoryRepository repositories;
    @Autowired
    PullRequestRepository pullRequests;
    @Autowired
    PullRequestCommitRepository commits;
    @Autowired
    PullRequestFileRepository files;
    @Autowired
    PullRequestAnalysisRepository analyses;
    @Autowired
    JdbcTemplate jdbc;

    User user;
    long repositoryId;
    long prId;
    long otherPrId;
    long prVersion;
    long otherPrVersion;

    @BeforeEach
    void fixture() {
        user = users.save(PullRequestFixture.user("input-version"));
        Project project = projects.save(Project.create(user, "버전"));
        GithubRepository repository = repositories.save(PullRequestFixture.repository(project, "org/backend"));
        repositoryId = repository.getId();
        prId = pullRequest(repository, 1);
        otherPrId = pullRequest(repository, 2);
        prVersion = version(prId);
        otherPrVersion = version(otherPrId);
    }

    @ParameterizedTest
    @ValueSource(strings = {"title = 'new'", "body = 'new'", "body = null", "head_sha = 'new'"})
    @DisplayName("PR 입력 컬럼이 바뀌면 그 PR의 버전만 1 오른다")
    void bumpsOnPullRequestInputChange(String assignment) {
        jdbc.update("UPDATE pull_requests SET " + assignment + " WHERE id = ?", prId);

        assertBumped(1, 0);
    }

    @ParameterizedTest
    @ValueSource(strings = {"additions = additions + 1", "collected_at = now()", "title = title"})
    @DisplayName("PR 입력과 무관한 변경은 버전을 올리지 않는다")
    void ignoresUnrelatedPullRequestChange(String assignment) {
        jdbc.update("UPDATE pull_requests SET " + assignment + " WHERE id = ?", prId);

        assertBumped(0, 0);
    }

    @Test
    @DisplayName("한 문장으로 커밋을 여러 건 넣으면 버전이 1 오른다")
    void bumpsOncePerCommitInsertStatement() {
        jdbc.update("""
                INSERT INTO pull_request_commits(pull_request_id, sha, message, authored_at, created_at)
                SELECT ?, 'bulk-' || n, '커밋 ' || n, now(), now() FROM generate_series(1, 50) n
                """, prId);

        assertBumped(1, 0);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "UPDATE pull_request_commits SET message = 'new' WHERE pull_request_id = ?",
            "DELETE FROM pull_request_commits WHERE pull_request_id = ?",
            "UPDATE pull_request_files SET path = 'src/New.java' WHERE pull_request_id = ?",
            "DELETE FROM pull_request_files WHERE pull_request_id = ?"})
    @DisplayName("커밋이나 변경 파일을 수정·삭제하면 버전이 1 오른다")
    void bumpsOnCommitAndFileChange(String sql) {
        jdbc.update(sql, prId);

        assertBumped(1, 0);
    }

    @Test
    @DisplayName("커밋을 다른 PR로 옮기면 두 PR의 버전이 모두 오른다")
    void bumpsBothPullRequestsWhenCommitMoves() {
        jdbc.update("UPDATE pull_request_commits SET pull_request_id = ? WHERE pull_request_id = ?",
                otherPrId, prId);

        assertBumped(1, 1);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "UPDATE pull_request_analyses SET status = 'RUNNING' WHERE pull_request_id = ?",
            "UPDATE pull_request_analyses SET head_sha = 'new' WHERE pull_request_id = ?",
            "UPDATE pull_request_analyses SET status = 'COMPLETED', summary = '요약', change_type = 'FEATURE' "
                    + "WHERE pull_request_id = ?",
            "DELETE FROM pull_request_analyses WHERE pull_request_id = ?"})
    @DisplayName("PR 분석 결과가 바뀌면 버전이 1 오른다")
    void bumpsOnAnalysisChange(String sql) {
        jdbc.update(sql, prId);

        assertBumped(1, 0);
    }

    @ParameterizedTest
    @ValueSource(strings = {"attempts = attempts + 1", "claimed_by = 'worker'", "updated_at = now()"})
    @DisplayName("PR 분석 결과와 무관한 변경은 버전을 올리지 않는다")
    void ignoresUnrelatedAnalysisChange(String assignment) {
        jdbc.update("UPDATE pull_request_analyses SET " + assignment + " WHERE pull_request_id = ?", prId);

        assertBumped(0, 0);
    }

    @Test
    @DisplayName("저장소 이름이 바뀌면 그 저장소의 모든 PR 버전이 오른다")
    void bumpsAllPullRequestsOnRepositoryRename() {
        jdbc.update("UPDATE repositories SET full_name = 'org/renamed' WHERE id = ?", repositoryId);

        assertBumped(1, 1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"default_branch = 'develop'", "last_synced_at = now()", "full_name = full_name"})
    @DisplayName("저장소의 다른 변경은 버전을 올리지 않는다")
    void ignoresUnrelatedRepositoryChange(String assignment) {
        jdbc.update("UPDATE repositories SET " + assignment + " WHERE id = ?", repositoryId);

        assertBumped(0, 0);
    }

    private long pullRequest(GithubRepository repository, int number) {
        var pr = pullRequests.save(PullRequestFixture.pullRequest(repository, null, number, "PR " + number));
        commits.save(PullRequestFixture.commit(pr, "sha" + number, "커밋"));
        files.save(PullRequestFixture.file(pr, "src/App.java"));
        analyses.save(PullRequestAnalysis.pending(pr, 5000L, user, pr.getHeadSha()));
        return pr.getId();
    }

    private void assertBumped(long expected, long expectedOther) {
        assertThat(version(prId) - prVersion).isEqualTo(expected);
        assertThat(version(otherPrId) - otherPrVersion).isEqualTo(expectedOther);
    }

    private long version(long id) {
        return jdbc.queryForObject("SELECT input_version FROM pull_requests WHERE id = ?", Long.class, id);
    }
}
