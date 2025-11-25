package com.tencent.supersonic.chat.server.util;

import com.tencent.supersonic.chat.api.pojo.request.ChatParseReq;
import com.tencent.supersonic.chat.server.pojo.ParseContext;
import com.tencent.supersonic.common.pojo.enums.Text2SQLType;
import com.tencent.supersonic.common.util.BeanMapper;
import com.tencent.supersonic.headless.api.pojo.request.QueryNLReq;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.CollectionUtils;

import java.util.Collections;
import java.util.Objects;
import java.util.Set;

@Slf4j
public class QueryReqConverter {

    public static QueryNLReq buildQueryNLReq(ParseContext parseContext) {
        QueryNLReq queryNLReq = new QueryNLReq();
        BeanMapper.mapper(parseContext.getRequest(), queryNLReq);

        // Priority order for text2SQLType:
        // 1. Agent's configured text2SQLType (HIGHEST PRIORITY - always use if available)
        // 2. Explicitly specified in request
        // 3. Default logic based on enableLLM
        Text2SQLType text2SQLType = parseContext.getRequest().getText2SQLType();
        log.info("==================== QueryReqConverter.buildQueryNLReq() ====================");
        log.info("Agent ID: {}, Agent Name: {}",
                parseContext.getAgent() != null ? parseContext.getAgent().getId() : null,
                parseContext.getAgent() != null ? parseContext.getAgent().getName() : null);
        log.info("Request text2SQLType: {}", text2SQLType);

        // ALWAYS prefer Agent's configuration if available (don't let request override it)
        if (parseContext.getAgent() != null && parseContext.getAgent().getText2SQLType() != null) {
            Text2SQLType agentText2SQLType = parseContext.getAgent().getText2SQLType();
            if (text2SQLType != null && !text2SQLType.equals(agentText2SQLType)) {
                log.info("Overriding request text2SQLType ({}) with Agent's text2SQLType ({})",
                        text2SQLType, agentText2SQLType);
            }
            text2SQLType = agentText2SQLType;
            log.info("Using Agent's text2SQLType: {}", text2SQLType);
        } else if (text2SQLType == null) {
            text2SQLType =
                    parseContext.enableLLM() ? Text2SQLType.LLM_OR_RULE : Text2SQLType.ONLY_RULE;
            log.info("Using default text2SQLType based on enableLLM({}): {}",
                    parseContext.enableLLM(), text2SQLType);
        }
        log.info("Final text2SQLType: {}, enableLLM: {}", text2SQLType, text2SQLType.enableLLM());
        queryNLReq.setText2SQLType(text2SQLType);

        queryNLReq.setDataSetIds(getDataSetIds(parseContext));
        queryNLReq.setChatAppConfig(parseContext.getAgent().getChatAppConfig());
        queryNLReq.setSelectedParseInfo(parseContext.getRequest().getSelectedParse());
        return queryNLReq;
    }

    private static Set<Long> getDataSetIds(ParseContext parseContext) {
        ChatParseReq chatParseReq = parseContext.getRequest();
        Set<Long> dataSetIds = parseContext.getAgent().getDataSetIds();
        Long requestDataSetId = chatParseReq.getDataSetId();

        if (Objects.nonNull(requestDataSetId)) {
            if (CollectionUtils.isEmpty(dataSetIds)) {
                return Collections.singleton(requestDataSetId);
            }
            dataSetIds.removeIf(dataSetId -> !dataSetId.equals(requestDataSetId));
        }
        return dataSetIds;
    }
}
