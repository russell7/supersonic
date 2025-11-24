package com.tencent.supersonic.common.pojo.enums;

public enum Text2SQLType {
    ONLY_RULE, LLM_ONLY, LLM_OR_RULE, NONE;

    public boolean enableLLM() {
        return this.equals(LLM_OR_RULE) || this.equals(LLM_ONLY);
    }

    public boolean enableRule() {
        return this.equals(ONLY_RULE) || this.equals(LLM_OR_RULE);
    }
}
