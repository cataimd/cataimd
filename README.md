# cataimd

cataimd 是一款 Android 本地 Markdown 笔记应用。笔记直接存成所选文件夹里的 `.md` 文件，不放进私有数据库，也不绑定封闭格式。当前公开仓库整理的是 v0.6.87 发布版对应的本地源码快照。

仓库地址：<https://github.com/cataimd/cataimd>

## 它解决什么问题

手机上写笔记时，常见的困扰是：文件被应用锁起来、换软件后不好迁移、资料多了找不到关联。cataimd 把笔记、分类和附件都放在你能选择的本地文件夹里，同时提供目录、搜索、相关笔记、关系图谱和设定校对这些整理工具。AI 是可选功能，需要自己填 API Key，只处理你授权范围内的笔记。

## 数据和存储

- 首次打开选择一个本地文件夹作为笔记仓库；应用通过 Android SAF 和 DocumentFile 读写 Markdown 文件。
- 分类对应文件夹，笔记对应 `.md` 文件，附件放在 `attachments` 子目录。
- 备份可以导出成 zip；也可以连接自己的 WebDAV 网盘上传、下载备份。
- 删除的笔记先进入回收站，可恢复、永久删除或清空；回收站保存在应用私有目录，卸载应用时会一并清除。

## 写作和阅读

- 新建笔记时填写标题、正文和分类，可插入思维导图或表格。
- 阅读模式支持标题、加粗、斜体、删除线、代码、引用、列表、待办、链接、表格、图片和文件附件。
- 编辑模式底部工具栏提供 Markdown 格式按钮；正文支持撤销和重做，连续输入会合并成一步操作。
- 有未保存修改时返回，会提示保存、不保存或取消。

### 自动目录

- 阅读时按 Markdown 标题层级生成目录，点击条目跳到对应位置。
- 目录可以保存回笔记，再次打开仍能定位到原来的位置。
- 已配置 AI 时，可让 AI 根据全文重新整理目录；生成失败会退回本地标题目录，不会让页面失去导航。

### 思维导图和表格

- 思维导图由标题和缩进列表组成，在正文里渲染成树状结构，可直接编辑节点、分支和层级。
- 表格始终是标准 Markdown 表格。编辑器按格子输入，支持增删行列和对齐方式，底层不会引入私有表格语法。

## 整理和检索

- 分类管理：首页是 Obsidian 风格文件树，分类可展开显示笔记，根目录笔记直接放在顶层；支持新建分类、移动笔记、查看分类内笔记数量。
- 置顶常用笔记；排序方式包括修改时间、名称 A→Z、名称 Z→A。
- 标题和正文全文搜索；从搜索结果进入笔记时，正文会高亮匹配关键词。
- 回收站支持恢复到原分类、永久删除和一键清空。

## 笔记之间的联系

### 相关笔记

打开一篇笔记时，应用根据本地关键词重合度，在正文末尾列出内容相近的其他笔记。这一步在本地完成，不需要联网。

### 关系图谱

笔记会作为节点展示在图谱里，关键词重合越多，连线关系越明显。图谱支持缩放、拖动平移，点击节点即可打开对应笔记。

### 设定校对

设定校对先跑本地规则，检查当前笔记和其他笔记之间数字、说法是否不一致；需要时再把当前笔记和候选关联笔记交给 AI 精查。修改前会核对原文摘抄，只有能在原文中找到对应内容的片段才用于展示或替换，避免 AI 改写后直接覆盖原文。

## AI 功能（可选）

- 提问范围可以限定为全部笔记，也可以只选择指定分类。
- 内置多个 OpenAI 兼容服务商预设，也支持自定义接口和模型。
- AI 搜索用于普通关键词检索不够直接的场景：模型基于授权笔记做总结，并列出相关笔记。
- 对话历史保存在本地；回复可复制或存成笔记，消息也可以附带图片或文件。
- 只有主动使用 AI 时，授权范围内的笔记内容才会发送到你自己配置的 AI 服务商。

## 备份、导入和分享

- 整库打包成 zip，包含分类文件夹、Markdown 笔记和附件。
- WebDAV 备份上传到用户自己的网盘；恢复备份时合并进现有笔记，同名文件会被覆盖。
- 可从系统文件选择器批量导入 Markdown 文件，也支持导入之前导出的备份 zip。
- 笔记可分享为 Markdown 文本；其他应用分享过来的 `.md` 文件或纯文本，也可以接收并保存为新笔记。

## 下载和运行

- Release 页面：<https://github.com/cataimd/cataimd/releases/tag/v.0687>
- 系统要求：Android 8.0（API 26）及以上。
- 首次使用建议新建一个空文件夹作为笔记仓库，例如 `Documents/cataimd`。

> 本仓库整理的是本地可保留的源码快照；APK 是对应的发布编译产物。编译产物无法还原成逐行原始 Kotlin 源码，反编译结果也不等同于原始工程代码。

## 技术栈

| 项目 | 说明 |
| --- | --- |
| 语言 | Kotlin |
| UI | Jetpack Compose，mochi-compose 组件库 |
| 存储 | Android SAF + DocumentFile，直接读写 `.md` |
| Markdown | 手写块级和行内解析渲染 |
| 其他依赖 | kotlinx.collections.immutable、Android DocumentFile |
| 构建配置 | minSdk 26，targetSdk 36，compileSdk 36，JDK 17 |

## 源码结构

```text
MainActivity.kt              应用入口和崩溃日志兜底
CatNoteApp.kt                主题装配、页面路由、底部标签
Theme.kt                     黑白灰阶主题
Data.kt                      偏好设置、本地笔记仓库、回收站、系统分享
Ai.kt                        AI 网络层，OpenAI 兼容聊天接口
ChatStore.kt                 AI 历史对话本地存取
Backup.kt                    zip 备份导出、导入，WebDAV 上传下载
MarkdownView.kt              Markdown 渲染器
MindMap.kt                   思维导图渲染和编辑
GraphScreen.kt               笔记关系图谱
RelatedNotes.kt              相关笔记推荐
Table.kt                     Markdown 表格可视化编辑
TocSheet.kt                  文章目录面板
ProofSheet.kt                设定校对面板
NotesScreen.kt               笔记主页、分类文件树和搜索
EditorScreen.kt              编辑器、阅读/编辑模式、格式工具栏、撤销重做
NewNoteScreen.kt             新建笔记页
AiScreen.kt                  AI 助手页
ProvidersScreen.kt           AI 服务商选择页
WebDavProvidersScreen.kt     WebDAV 网盘选择页
SettingsScreen.kt            设置页
ImportScreen.kt              笔记导入页
TrashScreen.kt               回收站
AboutScreen.kt               关于页
ShareReceiver.kt             系统分享接收
GlassPage.kt                 页面容器和毛玻璃效果
```

## 自行编译

需要 JDK 17 和 Android SDK（compileSdk 36）。

```bash
# 1. 先把 UI 组件库安装到本地 Maven
git clone --depth 1 https://github.com/feice11/mochi-compose.git
cd mochi-compose
./gradlew :mochi-compose:publishToMavenLocal

# 2. 编译 cataimd
cd cataimd
./gradlew :app:assembleRelease
```

生成的 APK 在 `app/build/outputs/apk/release/app-release.apk`。

## 许可证

[MIT License](LICENSE)，可自由使用、修改和分发。
