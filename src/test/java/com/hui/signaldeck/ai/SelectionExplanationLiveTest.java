package com.hui.signaldeck.ai;

import com.hui.signaldeck.constant.UserConstant;
import com.hui.signaldeck.mapper.SelectionMapper;
import com.hui.signaldeck.model.entity.User;
import com.hui.signaldeck.selection.SelectionScore;
import com.hui.signaldeck.service.impl.IndustrySelection;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.util.List;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** 显式启用时用虚构行情验证真实模型及输出检查，不读写用户账户或解读缓存。 */
@SpringBootTest
@EnabledIfSystemProperty(named="selection.explain.live",matches="true")
class SelectionExplanationLiveTest {
    @Autowired AnalysisController analysis;

    @Test void explainFixture() throws Exception {
        var selection = mock(IndustrySelection.class);
        var db = mock(SelectionMapper.class);
        var metrics = new SelectionScore.Metrics(52,50,47,49,13,7,.38,1.2,6.02,4,.87);
        var pick = new IndustrySelection.Pick("000000.SH","测试",1,
                new SelectionScore(8,null,metrics,List.of(),List.of(),List.of(),List.of()));
        when(selection.detail("demo",pick.code())).thenReturn(new IndustrySelection.Detail(
                "demo","000000.TI","2026-01-01",6,pick,List.of()));
        var mvc = MockMvcBuilders.standaloneSetup(new SelectionController(selection,analysis,db,null)).build();
        var result = mvc.perform(post("/selection/explain")
                .sessionAttr(UserConstant.USER_LOGIN_STATE,User.builder().id(1L).build())
                .contentType("application/json").content("{\"runId\":\"demo\",\"code\":\"000000.SH\"}")).andReturn();
        result.getAsyncResult(100000);
        String events = result.getResponse().getContentAsString(UTF_8);
        assertTrue(events.contains("event:done") && events.contains("event:delta"));
        verify(db).saveText(eq("demo"),eq(pick.code()),eq("v2"),anyString());
    }
}
