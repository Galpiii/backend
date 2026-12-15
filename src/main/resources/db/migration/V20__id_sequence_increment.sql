-- 엔티티 id를 IDENTITY 대신 시퀀스(allocationSize 50)로 받는다. Hibernate는 nextval 한 번으로
-- id 50개를 쓰므로, DB 시퀀스도 한 번에 50씩 올라가야 서로 겹치지 않는다.
-- IDENTITY 컬럼이 이미 가진 시퀀스(<테이블>_id_seq)를 그대로 쓰므로 테이블과 데이터는 바뀌지 않는다.
-- 컬럼 DEFAULT로 들어오는 행도 같은 시퀀스에서 받으므로 Hibernate가 받은 범위와 겹치지 않는다.
-- feature_match_current_* 는 id를 직접 넣는 테이블이라 대상이 아니다.
ALTER TABLE users ALTER COLUMN id SET INCREMENT BY 50;
ALTER TABLE user_oauth_tokens ALTER COLUMN id SET INCREMENT BY 50;
ALTER TABLE github_token_revocations ALTER COLUMN id SET INCREMENT BY 50;
ALTER TABLE ai_data_consents ALTER COLUMN id SET INCREMENT BY 50;
ALTER TABLE projects ALTER COLUMN id SET INCREMENT BY 50;
ALTER TABLE repositories ALTER COLUMN id SET INCREMENT BY 50;
ALTER TABLE spec_documents ALTER COLUMN id SET INCREMENT BY 50;
ALTER TABLE feature_sections ALTER COLUMN id SET INCREMENT BY 50;
ALTER TABLE features ALTER COLUMN id SET INCREMENT BY 50;
ALTER TABLE feature_requirements ALTER COLUMN id SET INCREMENT BY 50;
ALTER TABLE feature_issues ALTER COLUMN id SET INCREMENT BY 50;
ALTER TABLE duplicate_candidates ALTER COLUMN id SET INCREMENT BY 50;
ALTER TABLE split_feature_suggestions ALTER COLUMN id SET INCREMENT BY 50;
ALTER TABLE split_suggestion_requirements ALTER COLUMN id SET INCREMENT BY 50;
ALTER TABLE contributors ALTER COLUMN id SET INCREMENT BY 50;
ALTER TABLE pull_requests ALTER COLUMN id SET INCREMENT BY 50;
ALTER TABLE pull_request_files ALTER COLUMN id SET INCREMENT BY 50;
ALTER TABLE pull_request_commits ALTER COLUMN id SET INCREMENT BY 50;
ALTER TABLE pr_exclusions ALTER COLUMN id SET INCREMENT BY 50;
ALTER TABLE analysis_configs ALTER COLUMN id SET INCREMENT BY 50;
ALTER TABLE analysis_runs ALTER COLUMN id SET INCREMENT BY 50;
ALTER TABLE analysis_run_repositories ALTER COLUMN id SET INCREMENT BY 50;
ALTER TABLE pull_request_analyses ALTER COLUMN id SET INCREMENT BY 50;
ALTER TABLE feature_match_runs ALTER COLUMN id SET INCREMENT BY 50;
ALTER TABLE feature_match_targets ALTER COLUMN id SET INCREMENT BY 50;
ALTER TABLE feature_pr_matches ALTER COLUMN id SET INCREMENT BY 50;
ALTER TABLE feature_pr_match_requirements ALTER COLUMN id SET INCREMENT BY 50;
