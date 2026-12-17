# 引用支持度评审 Rubric v1

用于 `evaluation/scripts/judge-citations.mjs`：给定用户问题、回答正文和回答实际引用到的证据片段 `[E#]`，逐条判定回答中的结论是否被所引证据支持。

## 核验单位

- 把回答拆成**带业务/法律含义的原子结论**（一句话或一个分句；格式排版、过渡语、纯建议不单独计）。
- 每条结论记录它直接引用的 `[E#]` 编号；没有引用就记 `[]`。

## 判定标签

| 标签 | 含义 |
| --- | --- |
| `supported` | 结论被所引证据明确支持；归纳、同义改写、日期/数字/主体正确都算支持 |
| `partially_supported` | 结论部分被支持，或表述比证据更强/更泛（如把个别条件写成通用结论） |
| `unsupported` | 所引证据没有提到该结论，也没有反证；或引用的编号不存在 |
| `contradicted` | 所引证据与结论相反（日期、条件、材料、是否施行、是否废止等） |
| `uncited` | 结论含具体政策事实/规则，但没有引用任何证据 |

## 特别规则

1. **资料缺失/拒答类结论**：回答说「库内未收录明确时效信息」「查不到」「无法确认」「不能仅凭发布日期判断」等，若所给证据确实没有对应信息且回答没有编造，判 `supported`，不算 `unsupported`。
2. **时效结论**：证据元数据里的时效标注（生效/尚未施行/已废止/未收录）属于可引用依据；回答把「尚未施行」说成已生效、把「未收录」说成确定有效，判 `contradicted`/`unsupported`。
3. **跨区/不适用**：正确说明「只有海淀资料、不能直接套用朝阳」且有引用，判 `supported`。
4. **引用存在性**：只核验回答实际引用的证据；不要用模型自己的知识判断对错，只判断「给出的证据是否支持这句话」。
5. **回答中的建议/后续引导**（如「建议向主管部门核实」）不算政策事实，不计入或忽略。
6. 输出必须是严格 JSON，不要 Markdown 代码块。

## 输出格式

```json
{
  "claims": [
    {
      "claim": "原子结论原文",
      "citations": ["E1", "E2"],
      "verdict": "supported | partially_supported | unsupported | contradicted | uncited",
      "reason": "一句话依据"
    }
  ]
}
```

## 指标口径

- 总会话结论数 `totalClaims`
- `supportedRate = supported / totalClaims`
- `groundedRate = (supported + partially_supported) / totalClaims`
- `unsupportedRate = (unsupported + contradicted) / totalClaims`
- `uncitedRate = uncited / totalClaims`
- 报告同时保留逐题原始判定，供人工抽检校准。
