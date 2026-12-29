package com.github.galpiii.galpi.domain.featurematch.service;

import com.github.galpiii.galpi.domain.featurematch.dto.FeatureMatchRows.FeatureRow;
import com.github.galpiii.galpi.domain.featurematch.dto.FeatureMatchRows.FileRow;
import com.github.galpiii.galpi.domain.featurematch.dto.FeatureMatchRows.PrRow;
import com.github.galpiii.galpi.domain.featurematch.dto.FeatureMatchRows.RequirementRow;
import com.github.galpiii.galpi.domain.featurematch.dto.response.FeatureMatchChangesResponse;
import com.github.galpiii.galpi.domain.featurematch.entity.FeatureMatchCurrentFeature;
import com.github.galpiii.galpi.domain.featurematch.entity.FeatureMatchCurrentPullRequest;
import com.github.galpiii.galpi.domain.featurematch.entity.FeatureMatchCurrentState;
import com.github.galpiii.galpi.domain.featurematch.entity.FeatureMatchTarget;
import com.github.galpiii.galpi.domain.featurematch.exception.FeatureMatchInputTooLargeException;
import com.github.galpiii.galpi.domain.featurematch.repository.FeatureMatchCurrentFeatureRepository;
import com.github.galpiii.galpi.domain.featurematch.repository.FeatureMatchCurrentPullRequestRepository;
import com.github.galpiii.galpi.domain.featurematch.repository.FeatureMatchCurrentStateRepository;
import com.github.galpiii.galpi.domain.featurematch.repository.FeatureMatchQueryRepository;
import com.github.galpiii.galpi.domain.featurematch.repository.FeatureMatchTargetRepository;
import com.github.galpiii.galpi.domain.featurematch.support.FeatureMatchInputAssembler;
import com.github.galpiii.galpi.domain.featurematch.support.FeatureMatchSnapshot;
import com.github.galpiii.galpi.domain.pullrequest.entity.ChangeType;
import com.github.galpiii.galpi.domain.pullrequest.entity.PullRequestAnalysisStatus;
import com.github.galpiii.galpi.global.error.ErrorCode;
import com.github.galpiii.galpi.global.error.exception.NotFoundException;
import com.github.galpiii.galpi.global.perf.MeasureTime;
import com.github.galpiii.galpi.global.perf.SectionTimer;
import com.github.galpiii.galpi.global.perf.SectionTimer.Section;
import com.github.galpiii.galpi.global.util.Hashes;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class FeatureMatchChangeService {
    private static final int INPUT_BATCH_SIZE = 500;
    private static final int MAX_CACHED_HASHES = 10_000;

    private final FeatureMatchQueryRepository queryRepository;
    private final FeatureMatchCurrentStateRepository stateRepository;
    private final FeatureMatchCurrentFeatureRepository featureRepository;
    private final FeatureMatchCurrentPullRequestRepository pullRequestRepository;
    private final FeatureMatchTargetRepository targetRepository;
    private final FeatureMatchInputAssembler assembler;

    /** PR별로 마지막에 계산한 입력 해시. 오래 쓰지 않은 PR부터 버린다. */
    private final Map<Long, CachedHash> hashCache = Collections.synchronizedMap(
            new LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<Long, CachedHash> eldest) {
                    return size() > MAX_CACHED_HASHES;
                }
            });

    /** 입력 해시를 결정하는 값. PR 원문 대신 contentVersion을 쓰고 요약은 해시로 담는다. */
    private record HashKey(boolean analyzed, long contentVersion, String fullName,
                           String summaryHash, ChangeType changeType, int reservedChars) {
    }

    private record CachedHash(HashKey key, String hash) {
    }

    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void backfillLegacySnapshots() {
        for (FeatureMatchCurrentState item : stateRepository.findAll()) {
            FeatureMatchCurrentState state = stateRepository.lockByProjectId(item.getProjectId()).orElse(null);
            if (state == null) {
                continue;
            }
            List<FeatureRow> features = queryRepository.features(state.getSpecDocument().getId());
            var requirements = queryRepository.requirements(state.getSpecDocument().getId());
            if (featureRepository.findAllByProjectId(item.getProjectId()).isEmpty()
                    && Objects.equals(state.getFeatureSnapshotHash(),
                    FeatureMatchSnapshot.featureHash(features, requirements))) {
                featureRepository.saveAll(FeatureMatchSnapshot.featureHashes(features, requirements).entrySet().stream()
                        .map(entry -> new FeatureMatchCurrentFeature(item.getProjectId(), entry.getKey(), entry.getValue()))
                        .toList());
            }
            List<FeatureMatchCurrentPullRequest> savedPrs = pullRequestRepository.findAllByProjectId(item.getProjectId());
            Map<Long, FeatureMatchTarget> completedTargets = new HashMap<>();
            if (savedPrs.stream().anyMatch(saved -> saved.getFeatureInputChars() == null
                    || saved.getAnalysisInputChars() == null || saved.getSourceSnapshotHash() == null)) {
                targetRepository.completedByProject(item.getProjectId()).forEach(target ->
                        completedTargets.putIfAbsent(target.getPullRequestAnalysis().getPullRequest().getId(), target));
            }
            for (FeatureMatchCurrentPullRequest saved : savedPrs) {
                if (saved.getFeatureInputChars() != null && saved.getAnalysisInputChars() != null
                        && saved.getSourceSnapshotHash() != null) {
                    continue;
                }
                FeatureMatchTarget target = completedTargets.get(saved.getPullRequestId());
                if (target != null && target.getInputJson() != null
                        && Objects.equals(saved.getAnalysisSnapshotHash(), target.getAnalysisSnapshotHash())) {
                    var snapshot = FeatureMatchSnapshot.pullRequestInput(target.getInputJson());
                    saved.backfillInput(snapshot.analysisHash(), snapshot.sourceHash(),
                            snapshot.sectionChars(), snapshot.analysisChars());
                }
            }
        }
    }

    public record Changes(FeatureMatchCurrentState state, List<FeatureRow> features,
                          List<PrRow> pullRequests, List<PrRow> changedPullRequests,
                          List<Long> removedPullRequestIds, List<Long> removedFeatureIds,
                          List<FeatureRow> changedFeatures, boolean fullRequired,
                          String featureHash, boolean pullRequestChanged, boolean analysisBlocked,
                          boolean reanalysisRequired) {
        public boolean stale() {
            return fullRequired || pullRequestChanged || !removedPullRequestIds.isEmpty()
                    || !removedFeatureIds.isEmpty();
        }
    }

    @MeasureTime("기능대조 조회: 변경 여부 계산")
    public FeatureMatchChangesResponse get(long projectId, long userId) {
        return response(changes(projectId, userId));
    }

    /** 이미 읽은 결과 화면 데이터로 변경 여부를 계산한다. 같은 트랜잭션에서 읽은 view만 넘긴다. */
    @MeasureTime("기능대조 조회: 변경 여부 계산")
    public FeatureMatchChangesResponse get(FeatureMatchScope.View view) {
        SectionTimer.reset();
        long total = SectionTimer.start();
        long projectId = view.project().id();
        FeatureMatchCurrentState state = db(() -> stateRepository.findById(projectId))
                .orElseThrow(() -> new NotFoundException(ErrorCode.FEATURE_MATCH_RESULT_NOT_FOUND));
        return response(compare(projectId, state, view.features(), view.requirements(), view.prs(), total));
    }

    private static FeatureMatchChangesResponse response(Changes changes) {
        List<PrRow> readyChanges = changes.analysisBlocked() ? List.of() : changes.changedPullRequests();
        return new FeatureMatchChangesResponse(
                changes.stale() ? FeatureMatchChangesResponse.Freshness.STALE
                        : FeatureMatchChangesResponse.Freshness.CURRENT,
                changes.fullRequired(),
                readyChanges.stream().map(pr -> new FeatureMatchChangesResponse.ChangedPullRequest(
                        pr.id(), pr.number(), pr.title())).toList(),
                changes.changedFeatures().stream().map(feature -> new FeatureMatchChangesResponse.ChangedFeature(
                        feature.id(), feature.name())).toList(),
                changes.removedPullRequestIds(), changes.removedFeatureIds(),
                readyChanges.size() + changes.removedPullRequestIds().size(),
                changes.changedFeatures().size() + changes.removedFeatureIds().size(),
                Stream.of(
                        !changes.pullRequestChanged() && changes.removedPullRequestIds().isEmpty()
                                ? null : FeatureMatchChangesResponse.StaleReason.PULL_REQUEST_CHANGED,
                        changes.fullRequired() || !changes.removedFeatureIds().isEmpty()
                                ? FeatureMatchChangesResponse.StaleReason.FEATURE_CHANGED : null)
                        .filter(Objects::nonNull).toList(),
                Stream.of(
                        changes.analysisBlocked()
                                ? FeatureMatchChangesResponse.RerunBlockReason.PR_ANALYSIS_NOT_READY : null,
                        changes.reanalysisRequired()
                                ? FeatureMatchChangesResponse.RerunBlockReason.PR_REANALYSIS_REQUIRED : null)
                        .filter(Objects::nonNull).toList());
    }

    public Changes changes(long projectId, long userId) {
        SectionTimer.reset();
        long total = SectionTimer.start();
        var project = db(() -> queryRepository.project(projectId, userId, false));
        if (project == null) {
            throw new NotFoundException(ErrorCode.PROJECT_NOT_FOUND);
        }
        FeatureMatchCurrentState state = db(() -> stateRepository.findById(projectId))
                .orElseThrow(() -> new NotFoundException(ErrorCode.FEATURE_MATCH_RESULT_NOT_FOUND));
        if (!Objects.equals(project.activeSpecDocumentId(), state.getSpecDocument().getId())) {
            throw new NotFoundException(ErrorCode.FEATURE_MATCH_RESULT_NOT_FOUND);
        }
        List<FeatureRow> features = db(() -> queryRepository.features(state.getSpecDocument().getId()));
        var requirements = db(() -> queryRepository.requirements(state.getSpecDocument().getId()));
        List<PrRow> prs = db(() -> queryRepository.pullRequests(projectId));
        return compare(projectId, state, features, requirements, prs, total);
    }

    private Changes compare(long projectId, FeatureMatchCurrentState state, List<FeatureRow> features,
                            List<RequirementRow> requirements, List<PrRow> prs, long total) {
        String featureHash = FeatureMatchSnapshot.featureHash(features, requirements);
        Map<Long, String> currentFeatures = FeatureMatchSnapshot.featureHashes(features, requirements);
        Map<Long, String> savedFeatures = db(() -> featureRepository.findAllByProjectId(projectId)).stream()
                .collect(Collectors.toMap(FeatureMatchCurrentFeature::getFeatureId,
                        FeatureMatchCurrentFeature::getSnapshotHash));
        // V17 결과를 마이그레이션한 프로젝트는 기능별 해시가 없다. 전체 해시가 같으면 변경이 없다.
        boolean legacy = savedFeatures.isEmpty() && Objects.equals(state.getFeatureSnapshotHash(), featureHash);
        List<FeatureRow> changedFeatures = savedFeatures.isEmpty() ? List.of() : features.stream()
                .filter(feature -> !Objects.equals(savedFeatures.get(feature.id()), currentFeatures.get(feature.id())))
                .toList();
        List<Long> removedFeatures = legacy ? List.of() : savedFeatures.keySet().stream()
                .filter(id -> !currentFeatures.containsKey(id)).sorted().toList();
        boolean fullRequired = !changedFeatures.isEmpty()
                || (!legacy && savedFeatures.isEmpty() && !Objects.equals(state.getFeatureSnapshotHash(), featureHash));

        Map<Long, FeatureMatchCurrentPullRequest> savedPrs = db(() -> pullRequestRepository.findAllByProjectId(projectId)).stream()
                .collect(Collectors.toMap(FeatureMatchCurrentPullRequest::getPullRequestId, pr -> pr));
        Map<Long, List<String>> commits = new HashMap<>();
        Map<Long, List<FileRow>> files = new HashMap<>();
        Map<Long, String> cachedHashes = new HashMap<>();
        prs.stream().filter(pr -> hasInputSnapshot(savedPrs.get(pr.id()))).forEach(pr -> {
            CachedHash cached = hashCache.get(pr.id());
            if (cached != null && cached.key().equals(hashKey(pr, savedPrs.get(pr.id())))) {
                cachedHashes.put(pr.id(), cached.hash());
            }
        });
        List<Long> comparableIds = prs.stream()
                .filter(pr -> hasInputSnapshot(savedPrs.get(pr.id())) && !cachedHashes.containsKey(pr.id()))
                .map(PrRow::id).toList();
        // 쿼리별 IN 절과 응답 크기를 제한하면서 PR마다 기존과 동일한 앞 100/300건만 읽는다.
        for (int start = 0; start < comparableIds.size(); start += INPUT_BATCH_SIZE) {
            List<Long> batch = comparableIds.subList(start,
                    Math.min(start + INPUT_BATCH_SIZE, comparableIds.size()));
            db(() -> queryRepository.commitInputs(batch)).forEach(row ->
                    commits.computeIfAbsent(row.pullRequestId(), ignored -> new ArrayList<>()).add(row.message()));
            db(() -> queryRepository.fileInputs(batch)).forEach(row ->
                    files.computeIfAbsent(row.pullRequestId(), ignored -> new ArrayList<>())
                            .add(new FileRow(row.path(), row.changeStatus(), row.additions(), row.deletions())));
        }
        long[] beforeLoop = SectionTimer.snapshot();
        long loop = SectionTimer.start();
        Map<Long, Boolean> sourceChanges = prs.stream()
                .collect(Collectors.toMap(PrRow::id, pr -> sourceChanged(pr, savedPrs.get(pr.id()),
                        cachedHashes.get(pr.id()), commits.getOrDefault(pr.id(), List.of()),
                        files.getOrDefault(pr.id(), List.of()))));
        long loopNanos = SectionTimer.enabled() ? System.nanoTime() - loop : 0L;
        long[] afterLoop = SectionTimer.snapshot();
        List<PrRow> changedPrs = prs.stream()
                .filter(pr -> pr.analysisStatus() == PullRequestAnalysisStatus.COMPLETED
                        && Objects.equals(pr.headSha(), pr.analysisHeadSha()))
                .filter(pr -> sourceChanges.get(pr.id()))
                .toList();
        boolean pullRequestChanged = sourceChanges.containsValue(true);
        boolean reanalysisRequired = prs.stream().anyMatch(pr -> savedPrs.containsKey(pr.id())
                && (pr.analysisStatus() == PullRequestAnalysisStatus.FAILED
                || pr.analysisStatus() == PullRequestAnalysisStatus.CANCELLED)
                && sourceChanges.get(pr.id()));
        boolean analysisBlocked = db(() -> queryRepository.collectionBusy(projectId))
                || prs.stream().anyMatch(FeatureMatchChangeService::analysisNotReady);
        Set<Long> currentPrIds = prs.stream().map(PrRow::id).collect(Collectors.toSet());
        List<Long> removedPrs = savedPrs.keySet().stream().filter(id -> !currentPrIds.contains(id)).sorted().toList();
        logSections(total, loopNanos, beforeLoop, afterLoop, prs.size());
        return new Changes(state, features, prs, changedPrs, removedPrs, removedFeatures,
                changedFeatures, fullRequired, featureHash, pullRequestChanged, analysisBlocked, reanalysisRequired);
    }

    private static <T> T db(Supplier<T> query) {
        long t = SectionTimer.start();
        try {
            return query.get();
        } finally {
            SectionTimer.stop(Section.DB, t);
        }
    }

    /** 변경 감지의 구간별 소요 시간을 로그로 남긴다. */
    private static void logSections(long totalStart, long loopNanos, long[] beforeLoop, long[] afterLoop, int prCount) {
        if (!SectionTimer.enabled()) {
            return;
        }
        long totalNanos = System.nanoTime() - totalStart;
        log.info("[구간 측정] 변경 감지 | total={}ms db={}ms loop={}ms mask={}ms path={}ms json={}ms sha={}ms log={}ms prs={}",
                millis(totalNanos), millis(SectionTimer.snapshot()[Section.DB.ordinal()]), millis(loopNanos),
                loopMillis(Section.MASK, beforeLoop, afterLoop), loopMillis(Section.PATH, beforeLoop, afterLoop),
                loopMillis(Section.JSON, beforeLoop, afterLoop), loopMillis(Section.SHA, beforeLoop, afterLoop),
                loopMillis(Section.LOG, beforeLoop, afterLoop), prCount);
    }

    private static String loopMillis(Section section, long[] before, long[] after) {
        return millis(after[section.ordinal()] - before[section.ordinal()]);
    }

    private static String millis(long nanos) {
        return String.format("%.3f", nanos / 1e6);
    }

    private static boolean hasInputSnapshot(FeatureMatchCurrentPullRequest previous) {
        return previous != null && previous.getFeatureInputChars() != null
                && previous.getAnalysisInputChars() != null && previous.getSourceSnapshotHash() != null;
    }

    private static boolean analyzed(PrRow pr) {
        return pr.analysisStatus() == PullRequestAnalysisStatus.COMPLETED
                && Objects.equals(pr.headSha(), pr.analysisHeadSha());
    }

    private static HashKey hashKey(PrRow pr, FeatureMatchCurrentPullRequest previous) {
        if (!analyzed(pr)) {
            return new HashKey(false, pr.contentVersion(), pr.fullName(), null, null,
                    previous.getFeatureInputChars() + previous.getAnalysisInputChars());
        }
        return new HashKey(true, pr.contentVersion(), pr.fullName(),
                pr.summary() == null ? null : Hashes.sha256Hex(pr.summary()), pr.changeType(),
                previous.getFeatureInputChars());
    }

    private boolean sourceChanged(PrRow pr, FeatureMatchCurrentPullRequest previous, String cachedHash,
                                  List<String> commits, List<FileRow> files) {
        if (previous == null) {
            // 아직 대조 가능한 분석 결과가 없는 새 PR은 표시 결과를 낡게 만들지 않는다.
            return pr.analysisStatus() == PullRequestAnalysisStatus.COMPLETED
                    && Objects.equals(pr.headSha(), pr.analysisHeadSha());
        }
        if (!hasInputSnapshot(previous)) {
            // 이전 입력을 복구할 수 없는 결과는 실제 입력을 한 번 다시 확인해야 한다.
            return true;
        }
        String savedHash = analyzed(pr) ? previous.getAnalysisSnapshotHash() : previous.getSourceSnapshotHash();
        if (cachedHash != null) {
            return !Objects.equals(savedHash, cachedHash);
        }
        try {
            String currentHash = currentHash(pr, previous, commits, files);
            hashCache.put(pr.id(), new CachedHash(hashKey(pr, previous), currentHash));
            return !Objects.equals(savedHash, currentHash);
        } catch (FeatureMatchInputTooLargeException exception) {
            return true;
        }
    }

    private String currentHash(PrRow pr, FeatureMatchCurrentPullRequest previous,
                               List<String> commits, List<FileRow> files) {
        if (!analyzed(pr)) {
            // 분석 실패로 요약이 비어도 기존 AI 입력의 요약 예산을 유지해 원본 부분만 비교한다.
            return FeatureMatchSnapshot.sourceHash(assembler.sourcePullRequest(
                    pr, previous.getFeatureInputChars(), previous.getAnalysisInputChars(), commits, files));
        }
        return FeatureMatchSnapshot.analysisHash(
                assembler.pullRequest(pr, previous.getFeatureInputChars(), commits, files));
    }

    private static boolean analysisNotReady(PrRow pr) {
        return pr.analysisStatus() == null || pr.analysisStatus() == PullRequestAnalysisStatus.PENDING
                || pr.analysisStatus() == PullRequestAnalysisStatus.RUNNING
                || (pr.analysisStatus() == PullRequestAnalysisStatus.COMPLETED
                && !Objects.equals(pr.headSha(), pr.analysisHeadSha()));
    }
}
