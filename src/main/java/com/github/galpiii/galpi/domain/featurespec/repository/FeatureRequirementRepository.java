package com.github.galpiii.galpi.domain.featurespec.repository;

import com.github.galpiii.galpi.domain.featurespec.entity.FeatureRequirement;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

public interface FeatureRequirementRepository extends JpaRepository<FeatureRequirement, Long> {

    List<FeatureRequirement> findAllByFeatureIdOrderByDisplayOrderAscIdAsc(Long featureId);

    List<FeatureRequirement> findAllByFeatureIdInOrderByDisplayOrderAscIdAsc(Collection<Long> featureIds);

    /** 주어진 id 중 실제로 있는 요구사항의 id. 존재 확인을 한 건씩 하지 않고 한 번에 한다. */
    @Query("select requirement.id from FeatureRequirement requirement where requirement.id in :ids")
    List<Long> findExistingIds(@Param("ids") Collection<Long> ids);
}
