# LaTeX 交付文档

本目录包含根据实际源码、数据库迁移和测试记录生成的三套中文文档。已编译 PDF 位于 `output/`，系统运行截图位于 `figures/screenshots/`。

## 编译

推荐使用 MiKTeX 26.5 提供的 XeLaTeX。在三个文档子目录中分别执行两次，以更新目录、页码和交叉引用：

```powershell
xelatex -interaction=nonstopmode -halt-on-error main.tex
xelatex -interaction=nonstopmode -halt-on-error main.tex
```

文档通过 `../common-settings.tex` 共享 A4 版式，并相对引用截图。2026-10-15 的交付 PDF 使用 MiKTeX XeLaTeX 生成，中文字体已嵌入；VS Code 已安装 LaTeX Workshop，并配置为使用同一编译器。当前环境未安装 Perl，因此不采用依赖 Perl 的 `latexmk` 流程。

2026-11-05 交付复核：现有工程双遍重编译三份 PDF，项目说明书 29 页、操作手册 26 页、部署手册 21 页。文本抽取确认中文、目录和 49/49、3/3 回归结论；抽检封面、规则截图和新增章节页面，排版日志无 overfull、缺字或未定义命令警告。原页面未改，本轮没有新造截图。完整测试边界见 `docs/upgrade/05-regression-test-report.md`。

## 内容边界

- 所有页面截图来自实际运行系统，但数据均为模拟或合成数据。
- Yente 与 Fineract 仅完成适配器、契约和失败处理验证，未宣称真实服务联调成功。
- R004–R008、用户后台和正式监管报送等未实现能力在文档中明确列出；KYC 小流程已实现，但无自动提醒或强制双人分离。
