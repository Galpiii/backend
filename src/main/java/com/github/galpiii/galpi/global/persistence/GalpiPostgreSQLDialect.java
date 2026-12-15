package com.github.galpiii.galpi.global.persistence;

import org.hibernate.dialect.PostgreSQLDialect;
import org.hibernate.engine.jdbc.dialect.spi.DialectResolutionInfo;

/**
 * 시퀀스 목록을 {@code pg_sequences}에서 읽는다.
 *
 * <p>기본 방언은 {@code information_schema.sequences}를 보는데, PostgreSQL은 IDENTITY 컬럼이
 * 가진 시퀀스를 거기에 보여 주지 않는다. 그러면 스키마 검증이 {@code <테이블>_id_seq}를 없다고
 * 판단하고, 증가값(allocationSize)이 맞는지 확인하는 기동 검사도 건너뛴다.
 */
public class GalpiPostgreSQLDialect extends PostgreSQLDialect {

    public GalpiPostgreSQLDialect() {
    }

    /** 기본 방언처럼 접속한 DB 버전을 읽어 그 버전에 맞게 동작하도록 둔다. */
    public GalpiPostgreSQLDialect(DialectResolutionInfo info) {
        super(info);
    }

    @Override
    public String getQuerySequencesString() {
        return """
                select current_database() as sequence_catalog,
                       schemaname as sequence_schema,
                       sequencename as sequence_name,
                       start_value,
                       min_value as minimum_value,
                       max_value as maximum_value,
                       increment_by as increment
                from pg_sequences
                """;
    }
}
