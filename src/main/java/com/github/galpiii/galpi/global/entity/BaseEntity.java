package com.github.galpiii.galpi.global.entity;

import jakarta.persistence.Column;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.MappedSuperclass;
import lombok.Getter;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.OffsetDateTime;

@Getter
@MappedSuperclass
@EntityListeners(AuditingEntityListener.class)
public abstract class BaseEntity {

    /**
     * 시퀀스로 id를 미리 받아야 insert를 모아 배치로 보낼 수 있다. IDENTITY는 insert를 실행해야
     * id를 알 수 있어 Hibernate가 배치를 끈다.
     *
     * <p>시퀀스 이름은 {@code IdentitySequenceNamingStrategy}가 정한다. 한 번에 50개씩 받으며,
     * DB 시퀀스 증가값도 V20에서 50으로 맞췄다.
     */
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE)
    private Long id;

    @CreatedDate
    @Column(updatable = false)
    private OffsetDateTime createdAt;

    @LastModifiedDate
    private OffsetDateTime updatedAt;
}
