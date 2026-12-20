-- 内部研究批次。仅成功发布占用唯一键，未达覆盖率的批次可重试。
CREATE TABLE IF NOT EXISTS selection_run (
 id VARCHAR(36) PRIMARY KEY,
 board VARCHAR(12) NOT NULL,
 trade_day DATE NOT NULL,
 strategy VARCHAR(24) NOT NULL,
 state VARCHAR(20) NOT NULL,
 published_key VARCHAR(80) UNIQUE,
 summary_json LONGTEXT NOT NULL,
 created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
 INDEX ix_board_day (board,strategy,state,trade_day)
);
CREATE TABLE IF NOT EXISTS selection_result (
 run_id VARCHAR(36) NOT NULL,
 code VARCHAR(32) NOT NULL,
 eligible BOOLEAN NOT NULL,
 detail_json LONGTEXT NOT NULL,
 PRIMARY KEY(run_id,code),
 FOREIGN KEY(run_id) REFERENCES selection_run(id)
);
CREATE TABLE IF NOT EXISTS selection_explanation (
 run_id VARCHAR(36) NOT NULL,
 code VARCHAR(32) NOT NULL,
 prompt_version VARCHAR(16) NOT NULL,
 content TEXT NOT NULL,
 PRIMARY KEY(run_id,code,prompt_version),
 FOREIGN KEY(run_id,code) REFERENCES selection_result(run_id,code)
);
