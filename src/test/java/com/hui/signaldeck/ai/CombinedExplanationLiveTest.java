package com.hui.signaldeck.ai;

import com.hui.signaldeck.constant.UserConstant;
import com.hui.signaldeck.mapper.SelectionMapper;
import com.hui.signaldeck.model.entity.User;
import com.hui.signaldeck.selection.CombinedSelection;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** 仅显式指定已冻结的批次和候选时调用真实模型，不读写用户资料或解读缓存。 */
@SpringBootTest
@EnabledIfSystemProperty(named="combined.explain.live",matches="[0-9a-f-]{36},[0-9]{6}[.](SH|SZ|BJ)")
class CombinedExplanationLiveTest {
    @Autowired AnalysisController analysis;
    @Autowired CombinedSelection combined;

    @Test void explainCandidate() throws Exception {
        var args = System.getProperty("combined.explain.live").split(",");
        var db = mock(SelectionMapper.class);
        var mvc = MockMvcBuilders.standaloneSetup(new SelectionController(null,analysis,db,combined)).build();
        var result = mvc.perform(post("/selection/explain")
                .sessionAttr(UserConstant.USER_LOGIN_STATE,User.builder().id(1L).build())
                .contentType("application/json").content(
                        "{\"runId\":\"%s\",\"code\":\"%s\",\"combined\":true}".formatted(args[0],args[1]))).andReturn();
        result.getAsyncResult(100000);
        String events = result.getResponse().getContentAsString(UTF_8);
        assertTrue(events.contains("event:done") && events.contains("event:delta"),events);
        verify(db).saveText(eq(args[0]),eq(args[1]),anyString(),anyString());
    }
}
