package com.tencent.supersonic.chat.server.pojo;

import com.tencent.supersonic.chat.api.pojo.request.ChatParseReq;
import com.tencent.supersonic.chat.api.pojo.response.ChatParseResp;
import com.tencent.supersonic.chat.server.agent.Agent;
import com.tencent.supersonic.common.pojo.enums.Text2SQLType;
import lombok.Data;

import java.util.Objects;

@Data
public class ParseContext {
    private ChatParseReq request;
    private ChatParseResp response;
    private Agent agent;

    public ParseContext(ChatParseReq request, ChatParseResp response) {
        this.request = request;
        this.response = response;
    }

    public boolean enableNL2SQL() {
        return Objects.nonNull(agent) && agent.containsDatasetTool()
                && response.getSelectedParses().size() == 0;
    }

    public boolean enableLLM() {
        return !request.isDisableLLM();
    }

    public boolean needFeedback() {
        return agent.enableFeedback() && (Objects.isNull(request.getSelectedParse())
                && response.getSelectedParses().size() > 1);
    }

    public boolean needLLMParse() {
        if (!enableLLM()) {
            return false;
        }

        // LLM_ONLY mode: Always run LLM parsing independently
        boolean isLLMOnly = agent != null && agent.getText2SQLType() != null
                && agent.getText2SQLType() == Text2SQLType.LLM_ONLY;

        // LLM_OR_RULE mode: Run LLM parsing only if we have rule-based results to refine
        boolean hasRuleBasedResults = Objects.nonNull(request.getSelectedParse())
                || !response.getSelectedParses().isEmpty();

        // Parallel conditions: LLM_ONLY OR (LLM_OR_RULE with results)
        return isLLMOnly || hasRuleBasedResults;
    }
}
