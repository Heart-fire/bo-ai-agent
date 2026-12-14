# 第三方 Skill 与许可说明

更新：2026-12-14。记录项目中引用的外部 Skill/规范来源、许可与使用边界，避免侵权和误用。

## 1. dyz-gongwen-skills

| 项目 | 信息 |
| --- | --- |
| 仓库 | https://github.com/duyunzhoudyz/dyz-gongwen-skills |
| 作者 | duyunzhoudyz |
| 参考提交 | `9e7ff93`（2026-12-14 拉取） |
| 许可 | **PolyForm Noncommercial License 1.0.0**（个人与非商业免费；**商业使用需授权**；转载/再分发须保留署名与许可文本） |
| 版本 | v1.6.0（26 个 Skill：17 核心 + 5 行业包 + 4 专项包） |

### 1.1 本机安装（不进项目仓库）

按用户要求只安装了医院行业包到个人 Claude skills 目录：

- 安装位置：`C:\Users\Fen91\.claude\skills\gongwen-hospital\`（附 `LICENSE` 文件）
- 包含能力（8 类专用文书 + 审稿支撑）：
  1. 等级评审自评报告
  2. 绩效考核（绩效监测）自评分析
  3. 医疗质量分析报告（月/季/年）
  4. 不良事件根因分析（RCA）与 PDCA 案例
  5. 科室主任述职（DRG、CMI、现场口头稿）
  6. 党委会议、院长办公会议议题
  7. 医德医风和行风建设材料
  8. 院感与安全检查整改（含医保基金自查自纠报告）
  9. 投诉答复 / 投诉汇总分析
  10. 大型医院巡查自查报告
- 该行业包依赖的核心 Skill（`gongwen-draft`、`gongwen-report`、`gongwen-review`、`gongwen-format` 等）未安装；行业包内已自带 `references/_shared/` 所需规则。
- 另含 Python 机检脚本（`fact_diff.py`、`gongwen_lint.py`、`hospital_check.py`、`md2xlsx.py` 等），本机有 Python 时可使用；未接入本项目后端。

### 1.2 项目内的使用方式（已实现）

- 项目**未复制**该仓库的完整 Skill 文件或脚本进产品代码。
- 新增 `src/main/resources/skills/gongwen-writing/SKILL.md`：本项目自行编写的精简公文写作流程，参考 GB/T 9704-2012《党政机关公文格式》、《党政机关公文处理工作条例》以及 dyz-gongwen-skills 的公开写作规范（事实只用用户素材、缺失标【待补】、文种/层次/落款规范、防 AI 腔）。
- 页面「写作」模式使用该 Skill；不强制检索政策库，不编造单位名/文号/日期。
- 许可边界：若本产品后续商业化，使用/改编该第三方技能包（包括我们的精简改写若被认定为衍生作品）前，需先联系作者取得商业授权，或替换为完全自研/其他许可的规范来源。当前仅保留来源标注用于个人学习/非商业验证。

### 1.3 未接入的部分

- `gongwen-format` 的国标红头 `.docx` 排版与修复脚本、`md2xlsx.py` 等未接入；项目内 `PDFGenerationTool` 暂保留待替代（计划用开源库/Skill 方案替换）。
- 其他行业包（grassroots/university/k12/soe）与专项包（reply/worksite/personnel/quntuan）未安装。

## 2. 其他来源说明

- 原项目自有的 `beijing-policy-answer`、`beijing-policy-analysis`、`beijing-preparation` 为项目自研 Prompt，不涉及第三方许可。
- 公文写作引用国标：GB/T 9704-2012《党政机关公文格式》（国家标准，规范性引用）。
