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

2026-11-30 AML-UP-006：沿用本工程双遍 XeLaTeX 重编译并更新 `output/01-项目说明书.pdf`（30 页）、`output/02-系统操作手册.pdf`（26 页）；部署手册未改。编译日志未见 overfull、缺字或未定义命令。当前 MiKTeX 的 `pdfinfo/pdftoppm` 提示初次安装尚未配置，因此本轮未完成 PDF 文本抽取或逐页视觉抽检；新增报表页浏览器截图也因 Docker 无响应尚未产生。测试状态以 `docs/upgrade/v1.2/AML-UP-006-result.md` 为准，不把 PDF 编译当成系统功能验收。

2026-11-30 AML-UP-008 独立验收：三份现有工程双遍编译成功，临时 PDF 为 30、26、21 页；`pdfinfo` 可读取 A4 页数，`pdftotext` 可抽取中文和目录，抽看目录页排版正常。自动规则检测尚未实现，因此正文、截图和 `output/` 中此前未提交的 PDF 均未替换。本次只验证现有模板可编译，未做逐页视觉核验，也不以 PDF 编译代替功能验收。

2026-12-08 文档刷新：沿用本工程补工作台、账号治理、V10 与本轮测试边界，三份 PDF 双遍编译后分别为 32、27、21 页。工作台图为 2026-11-30 历史测试截图，本轮没有新运行截图；排版抽检和环境阻塞见 `docs/upgrade/documentation-refresh-report.md`。

## 内容边界

- 所有页面截图来自实际运行系统，但数据均为模拟或合成数据。
- Yente 与 Fineract 仅完成适配器、契约和失败处理验证，未宣称真实服务联调成功。
- R004–R008、动态权限编辑器和正式监管报送等未实现能力在文档中明确列出；用户基本管理及 KYC 小流程已实现，但 KYC 无自动提醒或强制双人分离。
