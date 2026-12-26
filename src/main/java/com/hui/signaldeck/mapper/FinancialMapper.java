package com.hui.signaldeck.mapper;

import org.apache.ibatis.annotations.*;
import java.util.List;

public interface FinancialMapper {
    @Select("SELECT detail_json FROM selection_result WHERE run_id=#{id} AND code=#{code}")
    String detail(@Param("id") String id, @Param("code") String code);

    @Select("SELECT detail_json FROM selection_result WHERE run_id=#{id} ORDER BY code")
    List<String> details(String id);

    @Select("SELECT raw_json FROM selection_financial WHERE code=#{code} AND report_period=#{period}")
    String snapshot(@Param("code") String code, @Param("period") String period);

    @Insert("INSERT INTO selection_financial(code,report_period,raw_json) VALUES(#{code},#{period},#{json})")
    void freeze(@Param("code") String code, @Param("period") String period, @Param("json") String json);

    @Select("SELECT result_json FROM selection_comparison WHERE run_id=#{id} AND strategy=#{strategy}")
    String result(@Param("id") String id, @Param("strategy") String strategy);

    @Select("SELECT created_at FROM selection_comparison WHERE run_id=#{id} AND strategy=#{strategy}")
    java.sql.Timestamp publishedAt(@Param("id") String id, @Param("strategy") String strategy);

    @Insert("INSERT INTO selection_comparison(run_id,strategy,report_period,result_json) VALUES(#{id},#{strategy},#{period},#{json})")
    void publish(@Param("id") String id, @Param("strategy") String strategy,
                 @Param("period") String period, @Param("json") String json);
}
