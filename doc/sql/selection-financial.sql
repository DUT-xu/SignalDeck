-- 首次有效观测只追加，保留上游字段及精度。评分批次和技术榜分别存储。
CREATE TABLE IF NOT EXISTS selection_financial (
 code VARCHAR(32) NOT NULL,
 report_period VARCHAR(8) NOT NULL,
 observed_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
 raw_json LONGTEXT NOT NULL,
 PRIMARY KEY(code, report_period)
);
CREATE TABLE IF NOT EXISTS selection_comparison (
 run_id VARCHAR(36) NOT NULL,
 strategy VARCHAR(24) NOT NULL,
 report_period VARCHAR(8) NOT NULL,
 created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
 result_json LONGTEXT NOT NULL,
 PRIMARY KEY(run_id, strategy),
 FOREIGN KEY(run_id) REFERENCES selection_run(id)
);
