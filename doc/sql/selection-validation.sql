-- 一个行业一个交易日只登记一次。双榜及全体有效样本的分数在当日冻结。
CREATE TABLE IF NOT EXISTS selection_tracking (
 run_id VARCHAR(36) PRIMARY KEY,
 board VARCHAR(12) NOT NULL,
 signal_day DATE NOT NULL,
 frozen_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
 snapshot_json LONGTEXT NOT NULL,
 UNIQUE KEY uk_tracking_day (signal_day,board),
 FOREIGN KEY(run_id) REFERENCES selection_run(id)
);
-- 同一批次同一持有期共用行情。缺口可重试，已核验的样本不随以后复权变化重写。
CREATE TABLE IF NOT EXISTS selection_performance (
 run_id VARCHAR(36) NOT NULL,
 horizon INT NOT NULL,
 checked_day DATE NOT NULL,
 complete BOOLEAN NOT NULL,
 result_json LONGTEXT NOT NULL,
 PRIMARY KEY(run_id,horizon),
 FOREIGN KEY(run_id) REFERENCES selection_tracking(run_id)
);
CREATE TABLE IF NOT EXISTS selection_statistics (
 run_id VARCHAR(36) NOT NULL,
 horizon INT NOT NULL,
 stats_json LONGTEXT NOT NULL,
 PRIMARY KEY(run_id,horizon),
 FOREIGN KEY(run_id,horizon) REFERENCES selection_performance(run_id,horizon)
);
