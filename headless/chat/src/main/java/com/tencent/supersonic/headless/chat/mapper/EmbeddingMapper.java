package com.tencent.supersonic.headless.chat.mapper;

import com.tencent.supersonic.common.pojo.enums.Text2SQLType;
import com.tencent.supersonic.common.util.ContextUtils;
import com.tencent.supersonic.common.util.JsonUtil;
import com.tencent.supersonic.headless.api.pojo.SchemaElement;
import com.tencent.supersonic.headless.api.pojo.SchemaElementMatch;
import com.tencent.supersonic.headless.api.pojo.SchemaElementType;
import com.tencent.supersonic.headless.api.pojo.SchemaMapInfo;
import com.tencent.supersonic.headless.api.pojo.enums.MapModeEnum;
import com.tencent.supersonic.headless.chat.ChatQueryContext;
import com.tencent.supersonic.headless.chat.knowledge.EmbeddingResult;
import com.tencent.supersonic.headless.chat.knowledge.builder.BaseWordBuilder;
import com.tencent.supersonic.headless.chat.knowledge.helper.HanlpHelper;
import dev.langchain4j.store.embedding.Retrieval;
import lombok.extern.slf4j.Slf4j;
import org.springframework.util.CollectionUtils;

import java.util.List;
import java.util.Objects;

/**
 * A mapper that recognizes schema elements with vector embedding.
 */
@Slf4j
public class EmbeddingMapper extends BaseMapper {

    @Override
    public boolean accept(ChatQueryContext chatQueryContext) {
        boolean b0 = MapModeEnum.LOOSE.equals(chatQueryContext.getRequest().getMapModeEnum());
        // Accept both LLM_OR_RULE and LLM_ONLY modes
        boolean b1 = chatQueryContext.getRequest().getText2SQLType().enableLLM();
        return b0 || b1;
    }

    public void doMap(ChatQueryContext chatQueryContext) {

        log.info("==================== EmbeddingMapper START ====================");
        log.info("Query Text: {}", chatQueryContext.getRequest().getQueryText());
        log.info("DataSet ID: {}", chatQueryContext.getRequest().getDataSetId());
        log.info("Map Mode: {}", chatQueryContext.getRequest().getMapModeEnum());
        log.info("Text2SQL Type: {}", chatQueryContext.getRequest().getText2SQLType());

        // TODO: 如果是在LOOSE执行过了，那么在LLM_OR_RULE阶段可以不用执行，所以这里缺乏一个状态来传递，暂时先忽略这个浪费行为吧
        SchemaMapInfo mappedInfo = chatQueryContext.getMapInfo();

        // 1. Query from embedding by queryText
        EmbeddingMatchStrategy matchStrategy = ContextUtils.getBean(EmbeddingMatchStrategy.class);
        log.info("Retrieving matches from vector database...");
        List<EmbeddingResult> matchResults = getMatches(chatQueryContext, matchStrategy);
        log.info("Retrieved {} raw matches from vector database", matchResults.size());

        // Process match results
        HanlpHelper.transLetterOriginal(matchResults);

        // 2. Build SchemaElementMatch based on match results
        log.info("Processing {} match results...", matchResults.size());
        int addedCount = 0;
        int skippedCount = 0;

        for (EmbeddingResult matchResult : matchResults) {
            Long elementId = Retrieval.getLongId(matchResult.getId());
            Long dataSetId = Retrieval.getLongId(matchResult.getMetadata().get("dataSetId"));

            // Skip if dataSetId is null
            if (Objects.isNull(dataSetId)) {
                log.debug("Skipping match with null dataSetId: name={}", matchResult.getName());
                skippedCount++;
                continue;
            }
            SchemaElementType elementType =
                    SchemaElementType.valueOf(matchResult.getMetadata().get("type"));

            // Special handling for MODEL type: expand to all dimensions of that model
            if (SchemaElementType.MODEL.equals(elementType)) {
                log.info(
                        "==================== MODEL Detected in EmbeddingMapper ====================");
                log.info("MODEL matched: id={}, name={}, detectWord={}, similarity={}", elementId,
                        matchResult.getName(), matchResult.getDetectWord(),
                        matchResult.getSimilarity());

                // Get all dimensions belonging to this model
                List<SchemaElement> modelDimensions = chatQueryContext.getSemanticSchema()
                        .getDimensions().stream()
                        .filter(dim -> dim.getModel() != null && dim.getModel().equals(elementId))
                        .collect(java.util.stream.Collectors.toList());

                log.info("Expanding MODEL [{}] to {} dimensions", elementId,
                        modelDimensions.size());

                // Add each dimension to mapInfo
                for (SchemaElement dimension : modelDimensions) {
                    // IMPORTANT: Use dimension's real name as word for correct schema prompt
                    // detectWord keeps MODEL's detectWord for tracing origin
                    // llmMatched=true bypasses MapFilter rules
                    SchemaElementMatch dimensionMatch = SchemaElementMatch.builder()
                            .element(dimension).frequency(BaseWordBuilder.DEFAULT_FREQUENCY)
                            .word(dimension.getName()) // Use dimension's real name
                            .similarity(matchResult.getSimilarity())
                            .detectWord(matchResult.getDetectWord()) // MODEL's detectWord for
                                                                     // tracing
                            .build();
                    // Mark as LLM matched to bypass MapFilter rules - THIS IS THE KEY!
                    dimensionMatch.setLlmMatched(true);

                    addToSchemaMap(chatQueryContext.getMapInfo(), dataSetId, dimensionMatch);
                    addedCount++;

                    log.info(
                            "  ✓ Added dimension [{}] (id={}) from MODEL [{}], word=[{}], detectWord=[{}]",
                            dimension.getName(), dimension.getId(), elementId, dimension.getName(),
                            matchResult.getDetectWord());
                }

                log.info("========================================================");
                continue; // Skip normal processing for MODEL type
            }

            SchemaElement schemaElement = getSchemaElement(dataSetId, elementType, elementId,
                    chatQueryContext.getSemanticSchema());

            // Skip if schemaElement is null
            if (schemaElement == null) {
                log.debug(
                        "Skipping match with null schemaElement: elementId={}, type={}, dataSetId={}",
                        elementId, elementType, dataSetId);
                skippedCount++;
                continue;
            }

            // Log detailed match information including model
            log.info("✓ MATCH ADDED - Name=[{}], DetectWord=[{}], Similarity=[{:.4f}], "
                    + "ElementId=[{}], DataSetId=[{}], Type=[{}], ModelId=[{}], ModelName=[{}], BizName=[{}]",
                    matchResult.getName(), matchResult.getDetectWord(), matchResult.getSimilarity(),
                    elementId, dataSetId, elementType, schemaElement.getModel(),
                    matchResult.getMetadata().getOrDefault("modelName", "N/A"),
                    schemaElement.getBizName());

            // Build SchemaElementMatch object
            SchemaElementMatch schemaElementMatch = SchemaElementMatch.builder()
                    .element(schemaElement).frequency(BaseWordBuilder.DEFAULT_FREQUENCY)
                    .word(matchResult.getName()).similarity(matchResult.getSimilarity())
                    .detectWord(matchResult.getDetectWord()).build();
            schemaElementMatch.setLlmMatched(matchResult.isLlmMatched());

            // 3. Add SchemaElementMatch to mapInfo
            addToSchemaMap(chatQueryContext.getMapInfo(), dataSetId, schemaElementMatch);
            addedCount++;
        }

        log.info("Processed {} results: {} added to mapInfo, {} skipped", matchResults.size(),
                addedCount, skippedCount);

        // Final summary
        if (CollectionUtils.isEmpty(matchResults)) {
            log.warn("⚠ No matches found in vector database for query: {}",
                    chatQueryContext.getRequest().getQueryText());
        }

        log.info("==================== EmbeddingMapper END ====================");
    }

}
