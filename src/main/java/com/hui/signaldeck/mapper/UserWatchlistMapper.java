package com.hui.signaldeck.mapper;

import com.hui.signaldeck.model.entity.UserWatchlist;
import com.mybatisflex.core.BaseMapper;
import com.mybatisflex.core.query.QueryWrapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.math.BigDecimal;
import java.util.List;

public interface UserWatchlistMapper extends BaseMapper<UserWatchlist> {
    default List<UserWatchlist> listActive(long userId) {
        return selectListByQuery(QueryWrapper.create()
                .eq("userId", userId).eq("isDelete", 0)
                .orderBy("isPinned", false).orderBy("sortOrder", true).orderBy("id", true));
    }

    /** 包含已取消的自选，用于区分首次导入和用户主动清空。 */
    @Select("SELECT EXISTS(SELECT 1 FROM user_watchlist WHERE userId = #{userId})")
    boolean hasHistory(@Param("userId") long userId);

    @Select("SELECT slotNo FROM user_watchlist WHERE userId = #{userId} AND isDelete = 0")
    List<Integer> occupiedSlots(@Param("userId") long userId);

    @Update("""
            UPDATE user_watchlist SET isDelete = 1, slotNo = NULL, isPinned = 0
            WHERE userId = #{userId} AND thscode = #{code} AND isDelete = 0
            """)
    int cancel(@Param("userId") long userId, @Param("code") String code);

    @Update("""
            UPDATE user_watchlist SET isPinned = #{pinned}, remark = #{remark}
            WHERE userId = #{userId} AND thscode = #{code} AND isDelete = 0
            """)
    int edit(@Param("userId") long userId, @Param("code") String code,
             @Param("pinned") boolean pinned, @Param("remark") String remark);

    /** 重新关注时保留旧备注，行情缺失时显式清除上一次的加入价。 */
    @Update("""
            UPDATE user_watchlist SET isDelete = 0, slotNo = #{slot}, sortOrder = #{position},
                followPrice = #{price,jdbcType=DECIMAL}, followTime = CURRENT_TIMESTAMP(3), isPinned = 0
            WHERE userId = #{userId} AND thscode = #{code} AND isDelete = 1
            """)
    int restore(@Param("userId") long userId, @Param("code") String code, @Param("slot") int slot,
                @Param("position") int position, @Param("price") BigDecimal price);

    /** 服务层已核对完整顺序和置顶分组，一条 UPDATE 写入该用户全部有效记录的序号。 */
    @Update("""
            <script>
            UPDATE user_watchlist SET sortOrder = CASE thscode
              <foreach collection="codes" item="code" index="idx">
                WHEN #{code} THEN #{idx} + 1
              </foreach>
              ELSE sortOrder END
            WHERE userId = #{userId} AND isDelete = 0
            </script>
            """)
    int reorder(@Param("userId") long userId, @Param("codes") List<String> codes);
}
