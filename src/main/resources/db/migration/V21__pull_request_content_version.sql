-- PR의 제목·본문·커밋·변경 파일이 바뀌면 커지는 버전. 값을 올리는 곳은 PullRequestWriter다.
ALTER TABLE pull_requests ADD COLUMN content_version BIGINT NOT NULL DEFAULT 0;
