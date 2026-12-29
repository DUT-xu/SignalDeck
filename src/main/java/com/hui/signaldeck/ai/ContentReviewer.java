package com.hui.signaldeck.ai;

/**
 * 可选的附加否决器。只接收最小化的模型输入或准备发布的文本，禁止记录原文。
 * 实现必须自行限制耗时。异常按拒绝处理，不能覆盖本地规则或修改内容。
 * 当前不注册实现，不产生额外模型请求。
 */
@FunctionalInterface
public interface ContentReviewer {
    enum Stage { INPUT, TECHNICAL_SECTION, SELECTION_REPORT }
    boolean allow(Stage stage, String text);
}
