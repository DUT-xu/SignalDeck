package com.hui.signaldeck.mapper;

import org.apache.ibatis.annotations.*;
import java.time.LocalDate;
import java.util.List;

public interface ValidationMapper {
    record Tracked(String board, LocalDate day) {}

    @Select("""
        SELECT board,signal_day AS `day` FROM selection_tracking
        WHERE signal_day BETWEEN #{start} AND #{end} AND (#{board}='' OR board=#{board})
        ORDER BY signal_day DESC,board
        """)
    List<Tracked> tracked(@Param("board") String board,@Param("start") LocalDate start,@Param("end") LocalDate end);

    @Select("SELECT run_id FROM selection_tracking WHERE run_id=#{id} FOR UPDATE")
    String lock(String id);

    @Update("UPDATE selection_tracking SET snapshot_json=#{json}, frozen_at=CURRENT_TIMESTAMP WHERE run_id=#{id}")
    void upgrade(@Param("id") String id,@Param("json") String json);

    @Insert("INSERT INTO selection_tracking(run_id,board,signal_day,snapshot_json) VALUES(#{id},#{board},#{day},#{json})")
    void freeze(@Param("id") String id,@Param("board") String board,@Param("day") LocalDate day,@Param("json") String json);

    @Select("SELECT snapshot_json FROM selection_tracking WHERE board=#{board} AND signal_day=#{day}")
    String frozen(@Param("board") String board,@Param("day") LocalDate day);

    @Select("""
        SELECT t.snapshot_json FROM selection_tracking t
        WHERE signal_day < #{day} AND
        (SELECT COUNT(*) FROM selection_performance p WHERE p.run_id=t.run_id AND p.complete=TRUE) < 5
        ORDER BY signal_day
        """)
    List<String> open(LocalDate day);

    @Select("SELECT result_json FROM selection_performance WHERE run_id=#{id} AND horizon=#{h}")
    String performance(@Param("id") String id,@Param("h") int horizon);

    @Select("SELECT horizon FROM selection_performance WHERE run_id=#{id} AND (complete=TRUE OR checked_day>=#{day})")
    List<Integer> checked(@Param("id") String id,@Param("day") LocalDate day);

    @Insert("""
        INSERT INTO selection_performance(run_id,horizon,checked_day,complete,result_json)
        VALUES(#{id},#{h},#{day},#{done},#{json})
        ON DUPLICATE KEY UPDATE checked_day=#{day}, complete=#{done}, result_json=#{json}
        """)
    void save(@Param("id") String id,@Param("h") int horizon,@Param("day") LocalDate day,
              @Param("done") boolean complete,@Param("json") String json);

    @Insert("""
        INSERT INTO selection_statistics(run_id,horizon,stats_json) VALUES(#{id},#{h},#{json})
        ON DUPLICATE KEY UPDATE stats_json=#{json}
        """)
    void summarize(@Param("id") String id,@Param("h") int horizon,@Param("json") String json);

    @Select("""
        SELECT s.stats_json FROM selection_statistics s JOIN selection_tracking t ON t.run_id=s.run_id
        WHERE s.horizon=#{h} AND t.signal_day BETWEEN #{start} AND #{end}
        AND (#{board}='' OR t.board=#{board}) ORDER BY t.signal_day,t.board
        """)
    List<String> statistics(@Param("board") String board,@Param("start") LocalDate start,
                            @Param("end") LocalDate end,@Param("h") int horizon);
}
