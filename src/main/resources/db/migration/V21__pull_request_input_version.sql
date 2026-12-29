-- 기능대조 AI 입력에 들어가는 값이 바뀔 때마다 1씩 올라간다.
ALTER TABLE pull_requests ADD COLUMN input_version BIGINT NOT NULL DEFAULT 0;

-- PR 본체 변경
CREATE FUNCTION pull_request_input_version_on_pull_request() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    NEW.input_version := OLD.input_version + 1;
    RETURN NEW;
END $$;

CREATE TRIGGER trg_pull_request_input_version
    BEFORE UPDATE ON pull_requests
    FOR EACH ROW
    WHEN ((NEW.title, NEW.body, NEW.head_sha, NEW.repository_id)
        IS DISTINCT FROM (OLD.title, OLD.body, OLD.head_sha, OLD.repository_id))
    EXECUTE FUNCTION pull_request_input_version_on_pull_request();

-- 커밋·변경 파일 변경
CREATE FUNCTION pull_request_input_version_from_new_rows() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    UPDATE pull_requests SET input_version = input_version + 1
     WHERE id IN (SELECT pull_request_id FROM new_rows);
    RETURN NULL;
END $$;

CREATE FUNCTION pull_request_input_version_from_old_rows() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    UPDATE pull_requests SET input_version = input_version + 1
     WHERE id IN (SELECT pull_request_id FROM old_rows);
    RETURN NULL;
END $$;

CREATE FUNCTION pull_request_input_version_from_both_rows() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    UPDATE pull_requests SET input_version = input_version + 1
     WHERE id IN (SELECT pull_request_id FROM old_rows
                  UNION SELECT pull_request_id FROM new_rows);
    RETURN NULL;
END $$;

CREATE TRIGGER trg_pull_request_commits_input_version_insert
    AFTER INSERT ON pull_request_commits
    REFERENCING NEW TABLE AS new_rows
    FOR EACH STATEMENT EXECUTE FUNCTION pull_request_input_version_from_new_rows();
CREATE TRIGGER trg_pull_request_commits_input_version_update
    AFTER UPDATE ON pull_request_commits
    REFERENCING OLD TABLE AS old_rows NEW TABLE AS new_rows
    FOR EACH STATEMENT EXECUTE FUNCTION pull_request_input_version_from_both_rows();
CREATE TRIGGER trg_pull_request_commits_input_version_delete
    AFTER DELETE ON pull_request_commits
    REFERENCING OLD TABLE AS old_rows
    FOR EACH STATEMENT EXECUTE FUNCTION pull_request_input_version_from_old_rows();

CREATE TRIGGER trg_pull_request_files_input_version_insert
    AFTER INSERT ON pull_request_files
    REFERENCING NEW TABLE AS new_rows
    FOR EACH STATEMENT EXECUTE FUNCTION pull_request_input_version_from_new_rows();
CREATE TRIGGER trg_pull_request_files_input_version_update
    AFTER UPDATE ON pull_request_files
    REFERENCING OLD TABLE AS old_rows NEW TABLE AS new_rows
    FOR EACH STATEMENT EXECUTE FUNCTION pull_request_input_version_from_both_rows();
CREATE TRIGGER trg_pull_request_files_input_version_delete
    AFTER DELETE ON pull_request_files
    REFERENCING OLD TABLE AS old_rows
    FOR EACH STATEMENT EXECUTE FUNCTION pull_request_input_version_from_old_rows();

-- PR 분석 결과 변경
CREATE FUNCTION pull_request_input_version_on_analysis() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP <> 'INSERT' THEN
        UPDATE pull_requests SET input_version = input_version + 1 WHERE id = OLD.pull_request_id;
    END IF;
    IF TG_OP = 'INSERT' OR (TG_OP = 'UPDATE' AND NEW.pull_request_id <> OLD.pull_request_id) THEN
        UPDATE pull_requests SET input_version = input_version + 1 WHERE id = NEW.pull_request_id;
    END IF;
    RETURN NULL;
END $$;

CREATE TRIGGER trg_pull_request_analyses_input_version_insert_delete
    AFTER INSERT OR DELETE ON pull_request_analyses
    FOR EACH ROW EXECUTE FUNCTION pull_request_input_version_on_analysis();
CREATE TRIGGER trg_pull_request_analyses_input_version_update
    AFTER UPDATE ON pull_request_analyses
    FOR EACH ROW
    WHEN ((OLD.status, OLD.head_sha, OLD.summary, OLD.change_type, OLD.pull_request_id)
        IS DISTINCT FROM (NEW.status, NEW.head_sha, NEW.summary, NEW.change_type, NEW.pull_request_id))
    EXECUTE FUNCTION pull_request_input_version_on_analysis();

-- 저장소 이름 변경
CREATE FUNCTION pull_request_input_version_on_repository() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
    UPDATE pull_requests SET input_version = input_version + 1 WHERE repository_id = NEW.id;
    RETURN NULL;
END $$;

CREATE TRIGGER trg_repositories_input_version
    AFTER UPDATE OF full_name ON repositories
    FOR EACH ROW
    WHEN (OLD.full_name IS DISTINCT FROM NEW.full_name)
    EXECUTE FUNCTION pull_request_input_version_on_repository();
