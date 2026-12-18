CREATE TABLE `user` (
    id BIGINT PRIMARY KEY,
    userAccount VARCHAR(256) NOT NULL UNIQUE,
    userPassword VARCHAR(512) NOT NULL,
    userName VARCHAR(256),
    userAvatar VARCHAR(1024),
    userProfile VARCHAR(1024),
    userRole VARCHAR(32) DEFAULT 'user',
    editTime TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    createTime TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updateTime TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    isDelete INT DEFAULT 0 NOT NULL
);

-- H2 MySQL 模式下复现用户自选表的名额、唯一键与外键。
CREATE TABLE user_watchlist (
    id BIGINT PRIMARY KEY,
    userId BIGINT NOT NULL REFERENCES `user`(id),
    thscode VARCHAR(9) NOT NULL,
    assetType VARCHAR(32) NOT NULL,
    slotNo INT,
    sortOrder INT NOT NULL CHECK (sortOrder > 0),
    isPinned TINYINT DEFAULT 0 NOT NULL,
    followPrice DECIMAL(18,4),
    followTime TIMESTAMP(3) DEFAULT CURRENT_TIMESTAMP(3) NOT NULL,
    remark VARCHAR(500),
    createTime TIMESTAMP(3) DEFAULT CURRENT_TIMESTAMP(3) NOT NULL,
    updateTime TIMESTAMP(3) DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) NOT NULL,
    isDelete TINYINT DEFAULT 0 NOT NULL,
    UNIQUE (userId, thscode),
    UNIQUE (userId, slotNo),
    CHECK ((isDelete=0 AND slotNo IS NOT NULL AND slotNo BETWEEN 1 AND 100)
           OR (isDelete=1 AND slotNo IS NULL))
);
