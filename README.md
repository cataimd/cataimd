# cataimd

**一款纯本地、离线优先的 Android Markdown 笔记应用。黑白极简界面，笔记就是你手机里的普通 `.md` 文件。**

由小猫咪开发 · 开源免费（MIT 协议）

---

## 它是什么

cataimd 是一个类似 Obsidian 的手机端笔记应用，但更轻、更简单：

- 笔记以标准 **Markdown 文件**存在你自己选的文件夹里，不加密、不上传、不锁定格式；
- 卸载应用、换手机、换软件，文件都还在，用任何编辑器都能打开；
- 想用 AI 的时候，填自己的 API Key，它就能基于**你授权的那些笔记**回答问题。

它**没有账号、没有云同步（App 内）、没有内购、没有广告、不收集任何数据**。备份通过导出 zip 文件或连接自己的 WebDAV 网盘完成。

---

## 功能

### 写作与阅读

- 新建笔记：标题 + 正文 + 分类 + 思维导图开关，切走标签页自动保存
- 阅读模式：手写 Markdown 渲染（标题、加粗、斜体、删除线、代码、引用、列表、待办、链接、表格）
- 编辑模式：无边框全屏输入，底部格式工具栏（加粗 / 斜体 / 删除线 / 标题一至三 / 列表 / 待办 / 引用 / 代码 / 链接）
- **撤销 / 重做**：连续打字的细碎改动合并成一步，撤回是整段退，不用一个字一个字按
- 思维导图：用「标题 + 缩进列表」写大纲，直接渲染成树状图
- Markdown 表格：像 Excel 一样点格子输入、增删行列、设置对齐，底层始终是标准 Markdown 表格
- 文章目录（TOC）：按标题层级解析，点条目跳到对应位置；可交给 AI 重新组织目录
- 有未保存修改时点返回会询问「保存 / 不保存 / 取消」；点 ✓ 保存后自动回到阅读模式

### 整理

- 分类：新建分类、笔记移动分类、分类内笔记计数
- 排序：按添加时间（新的在前）、名称 A→Z（中文按拼音）、名称 Z→A
- 置顶：常看的笔记钉在最上面
- 回收站：删除先入回收站，可以找回，也可以永久删除或一键清空
- 搜索：标题 + 正文全文搜索，命中关键词高亮

### 笔记之间的关联（纯本地计算，不联网）

- **关系图谱**：所有笔记画成节点，相关笔记之间连线；关键词重合越多，靠得越近、线越粗；支持双指缩放、拖动平移，点节点打开笔记
- **相关笔记**：打开一篇笔记时，正文末尾列出关键词重合度最高的其他笔记
- **设定校对**：本地规则先查一遍，也可把当前笔记和关联笔记一起交给 AI 精查；每条不一致都能一键修改

### AI（可选，用自己的 Key）

- 基于授权范围的笔记问答：可以限定只问某个分类，或全部笔记
- 预设 DeepSeek / OpenAI / Kimi / 智谱 GLM / 通义千问 / 硅基流动，也支持自定义接口；选完只要填 API Key
- AI 搜索：普通关键词搜不到时，让它读完所有笔记帮你总结
- 历史对话、长按回复复制 / 存成笔记、全屏输入

### 备份与迁移

- 把整棵笔记目录（分类文件夹、`.md`、`attachments` 附件）打包成 zip，导出到本地文件
- 支持连接自己的 **WebDAV** 网盘上传 / 下载备份；只用 Android 自带网络与 zip 能力，不引入第三方 SDK
- 从系统文件选择器批量导入 `.md`（比如整个 Obsidian 库），也支持导入备份 zip

### 其他

- 分享笔记为 Markdown 文本（微信、QQ、任何支持分享的 App）
- 接收系统分享过来的 Markdown / 纯文本
- 纯黑白主题，跟随系统深浅色，界面带毛玻璃质感

---

## 下载

当前仓库先公开**源码**，安装包（APK）后续再放到 Releases 页面，届时直接下载安装即可。

- 系统要求：Android 8.0（API 26）及以上
- 首次打开需要**选一个文件夹**作为笔记仓库（建议新建一个空文件夹，例如 `Documents/cataimd`）

---

## 怎么用

1. 打开应用 → 按提示选择存储文件夹，授予访问权限
2. 底部「新建」开始写第一篇笔记，写完点右上角 ✓
3. 「笔记」页看列表：右滑删除、长按置顶 / 移动分类 / 分享 / 重命名
4. 想用 AI：「设置 → AI 服务」选服务商、填 API Key，然后到「AI」页提问
5. 想备份：「设置 → 云备份」导出 zip，或配置 WebDAV 后上传 / 下载

> 一个小提醒：笔记存在你选的文件夹里，**别随手把这个文件夹删了**。备份也简单——整个文件夹复制走就行。

---

## 隐私

- 所有笔记只存在本机你选的文件夹里，应用不联网上传笔记、不做统计、不需要登录
- 只有在你主动使用 AI 功能时，才会把**你授权范围内的笔记内容**发送到你自己配置的 AI 服务商
- 回收站里的笔记存在应用私有目录，卸载应用会一起清除

---

## 技术栈

| 项目 | 说明 |
| --- | --- |
| 语言 | Kotlin |
| UI | Jetpack Compose，组件库 [mochi-compose](https://github.com/feice11/mochi-compose) |
| 存储 | 系统 SAF（Storage Access Framework）+ DocumentFile，直接读写 `.md` |
| Markdown 渲染 | 自己手写的块级 + 行内解析器，不依赖第三方渲染库 |
| 最低版本 | minSdk 26 / targetSdk 36 |

项目结构（`app/src/main/java/com/catnote/notes/`）：

```
MainActivity.kt      应用入口、崩溃日志兜底
CatNoteApp.kt        主题装配、页面路由、底部标签
Theme.kt             手写黑白灰阶主题
Data.kt              偏好设置、笔记仓库、回收站、系统分享
Ai.kt                AI 网络层（OpenAI 兼容格式）
ChatStore.kt         AI 历史对话本地存取
Backup.kt            zip 备份导出 / 导入、WebDAV 上传下载
MarkdownView.kt      Markdown 渲染器
MindMap.kt           思维导图渲染
GraphScreen.kt       笔记关系图谱
RelatedNotes.kt      相关笔记推荐
Table.kt             Markdown 表格可视化编辑
TocSheet.kt          文章目录面板
ProofSheet.kt        设定校对面板
NotesScreen.kt       笔记主页（分类 / 列表 / 搜索）
EditorScreen.kt      编辑器（阅读 + 编辑 + 格式工具栏 + 撤销重做）
NewNoteScreen.kt     新建笔记页
AiScreen.kt          AI 助手页
ProvidersScreen.kt   AI 服务商选择页
WebDavProvidersScreen.kt  WebDAV 网盘选择页
SettingsScreen.kt    设置页
ImportScreen.kt      导入页
TrashScreen.kt       回收站
AboutScreen.kt       关于页
ShareReceiver.kt     系统分享接收
GlassPage.kt         页面容器与毛玻璃
```

---

## 自己编译

需要 JDK 17、Android SDK（compileSdk 36）。

```bash
# 1. 先装 UI 组件库到本地 Maven
git clone --depth 1 https://github.com/feice11/mochi-compose.git
cd mochi-compose && ./gradlew :mochi-compose:publishToMavenLocal

# 2. 编译应用
cd cataimd
./gradlew :app:assembleRelease
# 产物：app/build/outputs/apk/release/app-release.apk
```

---

## 许可证

[MIT License](LICENSE)，可自由使用、修改、分发。
