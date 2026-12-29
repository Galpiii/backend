package com.github.galpiii.galpi.domain.featurematch;

import com.github.galpiii.galpi.domain.collection.entity.ChangeStatus;
import com.github.galpiii.galpi.domain.collection.entity.PullRequest;
import com.github.galpiii.galpi.domain.collection.pr.PullRequestWriter;
import com.github.galpiii.galpi.domain.collection.pr.PullRequestWriter.CollectedCommitData;
import com.github.galpiii.galpi.domain.collection.pr.PullRequestWriter.CollectedFileData;
import com.github.galpiii.galpi.domain.collection.pr.PullRequestWriter.CollectedPullRequestData;
import com.github.galpiii.galpi.domain.collection.repository.PullRequestRepository;
import com.github.galpiii.galpi.domain.featurematch.dto.FeatureMatchRows.PrRow;
import com.github.galpiii.galpi.domain.featurematch.dto.response.FeatureMatchChangesResponse;
import com.github.galpiii.galpi.domain.featurematch.entity.FeatureMatchCurrentPullRequest;
import com.github.galpiii.galpi.domain.featurematch.entity.FeatureMatchCurrentState;
import com.github.galpiii.galpi.domain.featurematch.repository.FeatureMatchCurrentFeatureRepository;
import com.github.galpiii.galpi.domain.featurematch.repository.FeatureMatchCurrentPullRequestRepository;
import com.github.galpiii.galpi.domain.featurematch.repository.FeatureMatchCurrentStateRepository;
import com.github.galpiii.galpi.domain.featurematch.repository.FeatureMatchQueryRepository;
import com.github.galpiii.galpi.domain.featurematch.repository.FeatureMatchRunRepository;
import com.github.galpiii.galpi.domain.featurematch.repository.FeatureMatchTargetRepository;
import com.github.galpiii.galpi.domain.featurematch.service.FeatureMatchChangeService;
import com.github.galpiii.galpi.domain.featurematch.support.FeatureMatchInputAssembler;
import com.github.galpiii.galpi.domain.featurematch.support.FeatureMatchSnapshot;
import com.github.galpiii.galpi.domain.featurespec.entity.SpecDocument;
import com.github.galpiii.galpi.domain.featurespec.repository.SpecDocumentRepository;
import com.github.galpiii.galpi.domain.github.dto.RepositorySnapshot;
import com.github.galpiii.galpi.domain.github.entity.GithubRepository;
import com.github.galpiii.galpi.domain.github.repository.GithubRepositoryRepository;
import com.github.galpiii.galpi.domain.project.entity.Project;
import com.github.galpiii.galpi.domain.project.repository.ProjectRepository;
import com.github.galpiii.galpi.domain.pullrequest.PullRequestFixture;
import com.github.galpiii.galpi.domain.pullrequest.entity.ChangeType;
import com.github.galpiii.galpi.domain.pullrequest.entity.PullRequestAnalysis;
import com.github.galpiii.galpi.domain.pullrequest.entity.SummaryFailureCode;
import com.github.galpiii.galpi.domain.pullrequest.repository.PullRequestAnalysisRepository;
import com.github.galpiii.galpi.domain.user.entity.User;
import com.github.galpiii.galpi.domain.user.repository.UserRepository;
import com.github.galpiii.galpi.support.IntegrationTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("기능대조 변경 감지 — 해시 재사용 결과가 새로 계산한 결과와 같다")
class FeatureMatchHashCacheIntegrationTest extends IntegrationTestSupport {

    private static final OffsetDateTime TIME = OffsetDateTime.parse("2026-01-01T00:00Z");

    enum Change {
        NONE(false), SAME_RECOLLECT(false), TITLE(true), BODY(true), COMMIT(true), FILE(true),
        SECRET_FILE(false), COMMIT_OVER_LIMIT(false), FILE_OVER_LIMIT(false),
        SUMMARY(true), CHANGE_TYPE(true), REPOSITORY_NAME(true),
        ANALYSIS_FAILED(false), TITLE_AND_ANALYSIS_FAILED(true);

        final boolean stale;

        Change(boolean stale) {
            this.stale = stale;
        }
    }

    @Autowired
    FeatureMatchChangeService changes;
    @Autowired
    PullRequestWriter pullRequestWriter;
    @Autowired
    FeatureMatchQueryRepository queries;
    @Autowired
    FeatureMatchCurrentStateRepository states;
    @Autowired
    FeatureMatchCurrentFeatureRepository currentFeatures;
    @Autowired
    FeatureMatchCurrentPullRequestRepository currentPullRequests;
    @Autowired
    FeatureMatchTargetRepository targets;
    @Autowired
    FeatureMatchInputAssembler assembler;
    @Autowired
    UserRepository users;
    @Autowired
    ProjectRepository projects;
    @Autowired
    GithubRepositoryRepository repositories;
    @Autowired
    SpecDocumentRepository documents;
    @Autowired
    PullRequestRepository pullRequests;
    @Autowired
    PullRequestAnalysisRepository analyses;
    @Autowired
    PlatformTransactionManager transactionManager;

    User user;
    Project project;
    GithubRepository repository;
    PullRequest pullRequest;

    @BeforeEach
    void fixture() {
        user = users.save(PullRequestFixture.user("hash-cache"));
        project = projects.save(Project.create(user, "해시"));
        repository = repositories.save(PullRequestFixture.repository(project, "org/backend"));
        SpecDocument document = SpecDocument.builder().project(project).user(user).fileName("spec.pdf").build();
        document.markCompleted();
        document = documents.save(document);
        project.attachSpecDocument(document.getId());
        project = projects.save(project);

        collect("제목", "본문", commits(100), files(300));
        pullRequest = pullRequests.findByRepositoryIdAndNumber(repository.getId(), 1).orElseThrow();
        PullRequestAnalysis analysis = PullRequestAnalysis.pending(pullRequest, 5000L, user, "head");
        analysis.complete("요약", ChangeType.FEATURE, "test");
        analyses.save(analysis);
        saveMatchedState(document);
    }

    @ParameterizedTest
    @EnumSource(Change.class)
    @DisplayName("입력이 바뀌어도, 안 바뀌어도 새로 계산한 결과와 같다")
    void sameResultAsFreshCalculation(Change change) {
        assertThat(changes.get(project.getId(), user.getId()).freshness())
                .isEqualTo(FeatureMatchChangesResponse.Freshness.CURRENT);

        apply(change);

        FeatureMatchChangesResponse fresh = freshResult();
        assertThat(fresh.freshness()).isEqualTo(change.stale
                ? FeatureMatchChangesResponse.Freshness.STALE : FeatureMatchChangesResponse.Freshness.CURRENT);
        assertThat(changes.get(project.getId(), user.getId())).isEqualTo(fresh);
        assertThat(changes.get(project.getId(), user.getId())).isEqualTo(fresh);
    }

    @Test
    @DisplayName("바뀐 내용을 되돌리면 다시 최신으로 표시한다")
    void currentAgainWhenContentIsReverted() {
        collect("새 제목", "본문", commits(100), files(300));
        assertThat(changes.get(project.getId(), user.getId()).freshness())
                .isEqualTo(FeatureMatchChangesResponse.Freshness.STALE);

        collect("제목", "본문", commits(100), files(300));

        assertThat(changes.get(project.getId(), user.getId())).isEqualTo(freshResult());
        assertThat(changes.get(project.getId(), user.getId()).freshness())
                .isEqualTo(FeatureMatchChangesResponse.Freshness.CURRENT);
    }

    private void apply(Change change) {
        switch (change) {
            case NONE -> {
            }
            case SAME_RECOLLECT -> collect("제목", "본문", commits(100), files(300));
            case TITLE -> collect("새 제목", "본문", commits(100), files(300));
            case BODY -> collect("제목", "새 본문", commits(100), files(300));
            case COMMIT -> collect("제목", "본문", commits(99), files(300));
            case FILE -> collect("제목", "본문", commits(100), files(299));
            case SECRET_FILE -> {
                List<CollectedFileData> files = files(300);
                files.set(0, file(".env", 99));
                collect("제목", "본문", commits(100), files);
            }
            case COMMIT_OVER_LIMIT -> collect("제목", "본문", commits(101), files(300));
            case FILE_OVER_LIMIT -> collect("제목", "본문", commits(100), files(301));
            case SUMMARY -> analyze("새 요약", ChangeType.FEATURE);
            case CHANGE_TYPE -> analyze("요약", ChangeType.BUGFIX);
            case REPOSITORY_NAME -> {
                repository.refresh(new RepositorySnapshot(repository.getGithubRepositoryId(), 5000L,
                        "org", "renamed", "org/renamed", true, "main", "https://github.com/org/renamed"));
                repositories.save(repository);
            }
            case ANALYSIS_FAILED -> failAnalysis();
            case TITLE_AND_ANALYSIS_FAILED -> {
                collect("새 제목", "본문", commits(100), files(300));
                failAnalysis();
            }
        }
    }

    /** 저장된 해시가 없는 새 서비스로 처음부터 계산한다. */
    private FeatureMatchChangesResponse freshResult() {
        FeatureMatchChangeService fresh = new FeatureMatchChangeService(
                queries, states, currentFeatures, currentPullRequests, targets, assembler);
        return new TransactionTemplate(transactionManager)
                .execute(status -> fresh.get(project.getId(), user.getId()));
    }

    private void collect(String title, String body, List<CollectedCommitData> commits, List<CollectedFileData> files) {
        pullRequestWriter.save(repository.getId(), new CollectedPullRequestData(
                1001L, 1, title, body, "main", "feature", "base", "head", "merge", TIME, TIME,
                files.size(), 1, 1, "https://github.com/org/backend/pull/1", 77L, "octocat", "https://avatar",
                List.of(), files, commits));
    }

    private void analyze(String summary, ChangeType changeType) {
        PullRequestAnalysis analysis = analyses.findByPullRequestId(pullRequest.getId()).orElseThrow();
        analysis.complete(summary, changeType, "test");
        analyses.save(analysis);
    }

    private void failAnalysis() {
        PullRequestAnalysis analysis = analyses.findByPullRequestId(pullRequest.getId()).orElseThrow();
        analysis.fail(SummaryFailureCode.PATCH_UNAVAILABLE, "patch를 받을 수 없음");
        analyses.save(analysis);
    }

    private void saveMatchedState(SpecDocument document) {
        PrRow row = queries.pullRequests(project.getId()).getFirst();
        var input = FeatureMatchSnapshot.pullRequestInput(assembler.assemble(List.of(), List.of(), row));
        states.save(new FeatureMatchCurrentState(project, document, null,
                FeatureMatchSnapshot.featureHash(List.of(), List.of())));
        currentPullRequests.save(new FeatureMatchCurrentPullRequest(project.getId(), pullRequest.getId(),
                input.analysisHash(), input.sourceHash(), input.sectionChars(), input.analysisChars()));
    }

    private static List<CollectedCommitData> commits(int count) {
        return IntStream.range(0, count).mapToObj(index -> new CollectedCommitData(
                "sha" + index, "커밋 " + index, "octocat", 77L, TIME)).toList();
    }

    /** 첫 파일은 AI 입력에서 빠지는 비밀 파일이다. */
    private static List<CollectedFileData> files(int count) {
        List<CollectedFileData> files = new ArrayList<>(List.of(file(".env", 1)));
        IntStream.range(1, count).forEach(index -> files.add(file("src/File" + index + ".java", 1)));
        return files;
    }

    private static CollectedFileData file(String path, int additions) {
        return new CollectedFileData(path, null, ChangeStatus.MODIFIED, additions, 0, additions, false);
    }
}
