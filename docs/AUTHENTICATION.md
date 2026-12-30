# 认证与请求流程

普通车友使用仪表、检查更新和凭码提交诊断都不要求注册账号。电脑推送助手分别校验本机管理页和配对车机。车况共享、蓝牙与局域网传输各自做权限检查。

## 一次推送如何到达车机

1. **电脑启动。** [station.py](../Computer/station.py) 的 program 启动两个监听器。Admin 只监听 127.0.0.1。Device 用 HTTPS 在所选私网地址提供服务，默认端口 8743。首次运行生成证书和私钥，也可指定已有证书。
2. **管理员打开面板。** 每个服务进程用 secrets.token_urlsafe(32) 生成随机管理密钥。启动链接把它放入 URL 的 # 片段。[panel.html](../Computer/panel.html) 读取后放进 sessionStorage，并从当前地址栏移除片段。管理请求携带 X-Panel-Key。Admin 校验 Host、管理密钥和 POST 的 Origin。打开页面本身不授予管理权限。
3. **车机核对电脑。** [PushControls](../DuoRange/src/PushControls.java) 通过 [StationTransport](../DuoRange/src/StationTransport.java) 读取服务器证书，再请求 GET /v1/hello 确认协议。首次发现的证书仍需人核对。两端显示 SHA-256 指纹前 12 位，可展开完整值。确认一致后才输入一次性配对码。后续 HTTPS 连接要求匹配已保存的证书。
4. **换取设备凭据。** POST /v1/pair 提交八位随机码。有效期 5 分钟，连续 5 次错误后失效，成功后立即作废。电脑返回随机设备编号和独立的 43 字符令牌。编号用于选车，令牌用于认证。
5. **车机等待。** 用户开启接收后，[PushService](../DuoRange/src/PushService.java) 使用 Authorization 请求头，以 Bearer 方式调用 GET /v1/wait。电脑按令牌确定设备，只取该设备的任务。长轮询每次最多约 20 秒。电脑点选文件或更新后，车机先收到名称、大小、类型、摘要和任务编号。
6. **确认和回执。** 等待本机决定时，车机用 GET /v1/item/{id} 核对任务。确认后通过 GET /v1/file/{id} 下载并检查长度、SHA-256。POST /v1/ack 回复收到、拒绝或失败。服务器按设备和任务编号共同检查归属。暂停会撤回未完成任务，恢复后不会自动补发。已经到达车机的文件无法远程收回。
7. **安装另行确认。** [UpdateRelease](../DuoRange/src/UpdateRelease.java) 比对包名、版本和安装签名等信息。[UpdatePage](../DuoRange/src/UpdatePage.java) 和 [UpdateInstaller](../DuoRange/src/UpdateInstaller.java) 负责本机确认与系统安装。接收成功只说明文件已经送达并校验。

## 凭据保存在何处

| 凭据 | 保存与撤销 |
|---|---|
| 面板密钥 | 服务进程内存、启动终端链接和浏览器标签页会话。停止服务后旧密钥失效。不要分享终端截图或管理链接。 |
| 电脑 TLS 私钥 | 默认在电脑用户目录的 .qinghuan-station/station.key。证书变化后需重新核对指纹并配对。 |
| 设备令牌 | 电脑的 paired.json 保存令牌 SHA-256 摘要。车机的 [PushStore](../DuoRange/src/PushStore.java) 把原始令牌、设备编号、服务器地址和 Base64 编码的证书写入应用私有 pc.pair 偏好文件。令牌没有额外加密。[清单](../DuoRange/AndroidManifest.xml) 关闭了应用备份。 |
| 失效与撤销 | 设备令牌没有定时过期或自动刷新机制。车机解除配对会清除本地记录。若设备丢失或令牌泄露，在电脑管理页解除该设备配对，使旧令牌失效并撤回该设备的待发文件。 |
| APK 签名材料 | [build.py](../build.py) 从环境变量读取密钥库路径和密码文件路径，仅供构建签名使用，与电脑配对无关。 |

## 其他信任边界

- [Telemetry](../DuoRange/src/Telemetry.java) 授权本机读取车况时检查允许的包名、调用 UID 和保存的应用签名身份。
- [Inbox](../Receiver/src/Inbox.java) 的局域网网页传输使用单独的八位码和 X-Code 请求头。这里用明文 HTTP，只在可信局域网使用。二维码不包含传输码。
- [TransferJob](../Receiver/src/TransferJob.java) 使用已配对的蓝牙设备和 RFCOMM，连接后再次检查所选对端。蓝牙传输不使用电脑的 Bearer 令牌。

操作步骤见[电脑端使用说明](../Computer/使用说明.md)。排查问题时先确认服务器地址、指纹、接收开关和配对状态。请勿提交真实令牌、配对文件、个人车辆记录或签名材料。

## 开机检查与用户选择

[UpdateJob](../DuoRange/src/UpdateJob.java) 通过 Android 系统任务读取固定的 GitHub 正式版清单。车机不需要 GitHub 令牌。使用自定义 HTTPS 来源时仅手动检查。请求不携带车辆数据、配对凭据或用户日志。GitHub 和下载服务可以看到正常的 HTTPS 访问元数据。

[UpdateTransport](../DuoRange/src/UpdateTransport.java) 只为本项目正式发布路径允许跳转到 GitHub 为该仓库分配的文件下载路径。自定义站点仍限同站跳转。客户端不会把临时下载签名链接写入持久化清单。选择「查看更新」只打开详情，用户另行选择下载和系统安装。

## 车友诊断如何发送

[DiagnosticReport](../DuoRange/src/DiagnosticReport.java) 在本机生成状态摘要及最多 20 条处理过的错误记录，包括应用与安卓版本、读车和投射状态、部分字段可用性和错误发生时间。不包含原始油电量、里程、经纬度、行程、主机配对令牌或原始系统日志。请核对预览后再决定。[DiagnosticSend](../DuoRange/src/DiagnosticSend.java) 不会定时上传，不会在失败后重发，不会同时向两个目的地提交。

- 云端由维护者登录生成 12 位收件码，1 小时内一次有效。车机向固定 HTTPS 收件地址发起一次 POST，正文仅含收件码与预览报告，不附电脑配对令牌，不跟随重定向。服务使用一次性码摘要，并在同一事务中写入报告和消耗该码。成功后保留回执供双方核对。只有收件箱所有者登录后能读取或删除报告，30 天后不可访问，后续使用时清理。网络服务仍会处理连接所需的常规元数据。
- 本地模式只向已配对电脑的 /v1/diagnostics 发送已确认内容，使用原有 HTTPS 证书绑定与设备凭据。管理页面在回环地址读取或删除本机收到的报告。电脑端仅在当前会话内最多暂存 30 份。
- 可点「仅保存本机」，通过系统文件选择器选择保存位置。取消预览不会发出报告。开机自启和版本检查都不会发送诊断。
