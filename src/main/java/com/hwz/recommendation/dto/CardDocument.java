package com.hwz.recommendation.dto;

import lombok.Value;

/** 模型只需要卡片主键和用于匹配的公开文本。 */
@Value
public class CardDocument {
    Long itemPk;
    String text;
}
