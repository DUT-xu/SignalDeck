-- SignalDeck 自选股。适用于 MySQL 8.0.16+，在已有 user 表的业务库中执行。
-- user.id 应为有符号 BIGINT，存储引擎应为 InnoDB。应用负责生成雪花 ID。
CREATE TABLE `user_watchlist` (
    `id`         BIGINT       NOT NULL COMMENT '自选记录 ID，由应用生成',
    `userId`     BIGINT       NOT NULL COMMENT '所属用户 ID',
    `thscode`    VARCHAR(9) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT '完整证券代码，如 600519.SH',
    `assetType`  VARCHAR(32) CHARACTER SET ascii COLLATE ascii_bin NOT NULL COMMENT 'a-share 或 a-share-index',
    `slotNo`     TINYINT UNSIGNED NULL COMMENT '每人 1 至 100 号名额，取消自选时置空',
    `sortOrder`  INT UNSIGNED NOT NULL COMMENT '用户列表中的顺序，从 1 开始，越小越靠前',
    `isPinned`   TINYINT      NOT NULL DEFAULT 0 COMMENT '是否置顶',
    `followPrice` DECIMAL(18,4) NULL COMMENT '本次加入时的行情快照价格或指数点位，缺失时为空',
    `followTime` DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '最近一次加入自选时间',
    `remark`     VARCHAR(500) NULL COMMENT '用户备注',
    `createTime` DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '首次加入时间',
    `updateTime` DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '最后变更时间',
    `isDelete`   TINYINT      NOT NULL DEFAULT 0 COMMENT '0 在自选中，1 已取消',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_watchlist_user_code` (`userId`, `thscode`),
    UNIQUE KEY `uk_watchlist_user_slot` (`userId`, `slotNo`),
    KEY `idx_watchlist_user_sort` (`userId`, `isDelete`, `isPinned` DESC, `sortOrder`, `id`),
    KEY `idx_watchlist_code_user` (`thscode`, `isDelete`, `userId`),
    CONSTRAINT `fk_watchlist_user` FOREIGN KEY (`userId`) REFERENCES `user` (`id`),
    CONSTRAINT `chk_watchlist_code` CHECK (CHAR_LENGTH(`thscode`) = 9 AND `thscode` REGEXP '^[0-9]{6}[.](SH|SZ|BJ)$'),
    CONSTRAINT `chk_watchlist_order` CHECK (`sortOrder` > 0),
    CONSTRAINT `chk_watchlist_type` CHECK (`assetType` IN ('a-share','a-share-index')),
    CONSTRAINT `chk_watchlist_pinned` CHECK (`isPinned` IN (0, 1)),
    CONSTRAINT `chk_watchlist_price` CHECK (`followPrice` IS NULL OR `followPrice` > 0),
    CONSTRAINT `chk_watchlist_slot` CHECK (
        (`isDelete` = 0 AND `slotNo` IS NOT NULL AND `slotNo` BETWEEN 1 AND 100)
        OR (`isDelete` = 1 AND `slotNo` IS NULL)
    ),
    CONSTRAINT `chk_watchlist_deleted` CHECK (`isDelete` IN (0, 1))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户自选股及指数';
