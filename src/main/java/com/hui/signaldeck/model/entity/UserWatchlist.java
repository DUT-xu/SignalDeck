package com.hui.signaldeck.model.entity;

import com.mybatisflex.annotation.Id;
import com.mybatisflex.annotation.Table;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 自选记录。取消关注时保留记录和备注，释放 slotNo 供其他股票使用。 */
@Data
@Table(value = "user_watchlist", camelToUnderline = false)
public class UserWatchlist {
    @Id
    private Long id;
    private Long userId;
    private String thscode;
    private String assetType;
    private Integer slotNo;
    private Integer sortOrder;
    private Boolean isPinned;
    private BigDecimal followPrice;
    private LocalDateTime followTime;
    private String remark;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    // 初始化检测和恢复关注均需访问已取消记录，由 Mapper 显式限定状态。
    private Integer isDelete;
}
