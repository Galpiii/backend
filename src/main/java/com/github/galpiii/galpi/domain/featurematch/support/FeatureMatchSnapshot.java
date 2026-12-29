package com.github.galpiii.galpi.domain.featurematch.support;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.galpiii.galpi.ai.dto.FeatureMatchingRequest;
import com.github.galpiii.galpi.domain.featurematch.dto.FeatureMatchRows.FeatureRow;
import com.github.galpiii.galpi.domain.featurematch.dto.FeatureMatchRows.RequirementRow;
import com.github.galpiii.galpi.global.perf.SectionTimer;
import com.github.galpiii.galpi.global.perf.SectionTimer.Section;
import com.github.galpiii.galpi.global.util.Hashes;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class FeatureMatchSnapshot {
    private static final ObjectMapper JSON = new ObjectMapper();

    private FeatureMatchSnapshot() {
    }

    public static List<FeatureMatchingRequest.Section> sections(List<FeatureRow> features, List<RequirementRow> requirements) {
        Map<Long, List<FeatureMatchingRequest.Feature>> grouped = new LinkedHashMap<>();
        for (FeatureRow f : features) {
            List<FeatureMatchingRequest.Requirement> reqs = requirements.stream().filter(r -> r.featureId() == f.id())
                    .map(r -> new FeatureMatchingRequest.Requirement(r.id(), r.content())).toList();
            grouped.computeIfAbsent(f.sectionId(), ignored -> new ArrayList<>())
                    .add(new FeatureMatchingRequest.Feature(f.id(), f.name(), reqs));
        }
        return grouped.entrySet().stream().map(entry -> new FeatureMatchingRequest.Section(entry.getKey(),
                features.stream().filter(f -> Objects.equals(f.sectionId(), entry.getKey()))
                        .findFirst().map(FeatureRow::sectionTitle).orElse(null), entry.getValue())).toList();
    }

    public static String featureHash(List<FeatureRow> features, List<RequirementRow> requirements) {
        // 검토 여부는 매칭의 의미를 바꾸지 않는다. 이름/요구사항/섹션/순서만 비교한다.
        return sha256(json(sections(features, requirements)));
    }

    public static Map<Long, String> featureHashes(List<FeatureRow> features, List<RequirementRow> requirements) {
        Map<Long, String> hashes = new LinkedHashMap<>();
        for (FeatureRow feature : features) {
            List<RequirementRow> owned = requirements.stream()
                    .filter(requirement -> requirement.featureId() == feature.id()).toList();
            hashes.put(feature.id(), sha256(json(Arrays.asList(
                    feature.sectionId(), feature.sectionTitle(), feature.sectionOrder(),
                    feature.name(), feature.displayOrder(),
                    owned.stream().map(requirement -> Arrays.asList(
                            requirement.id(), requirement.content(), requirement.displayOrder())).toList()))));
        }
        return hashes;
    }

    public record PullRequestInput(int sectionChars, int analysisChars, String analysisHash, String sourceHash) {
    }

    public static PullRequestInput pullRequestInput(String inputJson) {
        FeatureMatchingRequest request = parseRequest(inputJson);
        FeatureMatchingRequest.PullRequest pr = request.pullRequest();
        FeatureMatchingRequest.PullRequest withoutAnalysis = new FeatureMatchingRequest.PullRequest(
                pr.repositoryName(), pr.title(), pr.body(), null, null, pr.commitMessages(), pr.changedFiles());
        return new PullRequestInput(json(request.sections()).length(),
                json(pr).length() - json(withoutAnalysis).length(),
                analysisHash(pr), sourceHash(pr));
    }

    public static String analysisHash(FeatureMatchingRequest.PullRequest pr) {
        return sha256(json(pr));
    }

    public static String sourceHash(FeatureMatchingRequest.PullRequest pr) {
        return sha256(json(Arrays.asList(pr.repositoryName(), pr.title(), pr.body(),
                pr.commitMessages(), pr.changedFiles())));
    }

    public static String json(Object value) {
        long t = SectionTimer.start();
        try {
            return JSON.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("대조 입력을 직렬화할 수 없습니다.", e);
        } finally {
            SectionTimer.stop(Section.JSON, t);
        }
    }

    private static String sha256(String value) {
        long t = SectionTimer.start();
        try {
            return Hashes.sha256Hex(value);
        } finally {
            SectionTimer.stop(Section.SHA, t);
        }
    }

    public static FeatureMatchingRequest parseRequest(String value) {
        try {
            return JSON.readValue(value, FeatureMatchingRequest.class);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("대조 입력을 읽을 수 없습니다.", e);
        }
    }

    public static Map<Long, String> parseFeatureHashes(String value) {
        try {
            return JSON.readValue(value, new TypeReference<>() {});
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("기능 스냅샷을 읽을 수 없습니다.", e);
        }
    }

}
