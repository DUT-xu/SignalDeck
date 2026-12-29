package com.hui.signaldeck.mapper;

import com.hui.signaldeck.model.entity.SelectionRun;
import com.mybatisflex.core.BaseMapper;
import org.apache.ibatis.annotations.*;
import java.util.List;

public interface SelectionMapper extends BaseMapper<SelectionRun> {
    record Row(String code, boolean eligible, String json) {}

    @Select("SELECT summary_json FROM selection_run WHERE board=#{board} AND strategy=#{strategy} AND state='READY' ORDER BY trade_day DESC LIMIT 1")
    String latest(@Param("board") String board, @Param("strategy") String strategy);

    @Select("SELECT created_at FROM selection_run WHERE id=#{id}")
    java.sql.Timestamp publishedAt(String id);

    @Insert("""
        <script>
        INSERT INTO selection_result(run_id,code,eligible,detail_json) VALUES
        <foreach collection="rows" item="r" separator=",">(#{id},#{r.code},#{r.eligible},#{r.json})</foreach>
        </script>
        """)
    void saveRows(@Param("id") String id, @Param("rows") List<Row> rows);

    @Select("""
        SELECT r.detail_json FROM selection_result r JOIN selection_run s ON s.id=r.run_id
        WHERE r.run_id=#{id} AND r.code=#{code} AND r.eligible=TRUE AND s.state='READY'
        """)
    String detail(@Param("id") String id, @Param("code") String code);

    @Select("SELECT content FROM selection_explanation WHERE run_id=#{id} AND code=#{code} AND prompt_version=#{version}")
    String cached(@Param("id") String id,@Param("code") String code,@Param("version") String version);

    @Insert("INSERT INTO selection_explanation(run_id,code,prompt_version,content) VALUES(#{id},#{code},#{version},#{content})")
    void saveText(@Param("id") String id,@Param("code") String code,@Param("version") String version,@Param("content") String content);

    // 仅替换刚刚复核未通过的旧值，不覆盖其他实例已修复的解读。
    @Update("""
            UPDATE selection_explanation SET content=#{content}
            WHERE run_id=#{id} AND code=#{code} AND prompt_version=#{version} AND content=#{previous}
            """)
    int replaceRejected(@Param("id") String id, @Param("code") String code, @Param("version") String version,
                        @Param("previous") String previous, @Param("content") String content);
}
