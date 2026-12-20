package com.hui.signaldeck.mapper;

import com.hui.signaldeck.model.entity.User;
import com.mybatisflex.core.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 用户 映射层。
 *
 */
public interface UserMapper extends BaseMapper<User> {
    /** 自选列表可能为空，锁定用户行可串行处理同一账号的首次写入。 */
    @Select("SELECT id FROM `user` WHERE id = #{userId} AND isDelete = 0 FOR UPDATE")
    Long lockActiveUser(@Param("userId") long userId);
}
