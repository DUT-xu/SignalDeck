package com.hui.signaldeck.selection;

import com.hui.signaldeck.service.impl.IndustrySelection;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.*;
import org.springframework.stereotype.Component;
import java.util.Arrays;

@Component
@EnableScheduling
@ConditionalOnProperty(name="selection.enabled",havingValue="true")
public class SelectionSchedule {
    private final IndustrySelection selection;
    private final String boards;
    public SelectionSchedule(IndustrySelection selection,@Value("${selection.warm-boards:}") String boards) {
        this.selection = selection;
        this.boards = boards;
    }

    /** 仅预热配置的常用行业，不遍历全市场。交易日判断及批次去重与普通请求共用。 */
    @Scheduled(cron="0 30 15 * * MON-FRI",zone="Asia/Shanghai")
    public void warm() {
        Arrays.stream(boards.split(",")).map(String::strip).filter(s -> s.matches("[0-9]{6}\\.TI"))
                .distinct().limit(3).forEach(board -> selection.read(board,-1L));
    }
}
