# 文档 · docs

本目录是**前端、后端共用的文档目录**，两位负责人都可以新增和修改这里的文档。

## 硬性要求

> **每次提交（Pull Request）至少包含一个 `docs/` 下的文档文件。**

- 该文件必须是**新增或修改**的文档，不能只是删除文档；
- 支持的文档扩展名：`.md`、`.mdx`、`.txt`、`.rst`、`.adoc`、`.doc`、`.docx`、`.pdf`；
- 只提交代码、没有文档的 Pull Request 会被 `Path ownership guard` 检查拦截；
- 文档内容应与本次代码改动相关，建议写清楚改了什么、怎么使用、如何测试。

## 目录与命名建议

```text
docs/
├── README.md              本说明
├── TEMPLATE.md            文档模板
├── frontend/              前端相关文档
│   └── login-page.md
├── backend/               后端相关文档
│   └── user-api.md
└── meetings/              会议纪要等共享文档
    └── 2026-12-25-kickoff.md
```

文件名建议使用小写英文、数字和连字符，例如 `login-page.md`、`user-api.md`。

## 快速开始

1. 复制 `TEMPLATE.md` 为本次文档，例如 `docs/frontend/login-page.md`；
2. 按模板填写变更说明、使用方式和测试情况；
3. 与本次代码一起提交，并推送分支、创建 Pull Request。

提交步骤和分支命名见根目录的 `CONTRIBUTING.md`。
