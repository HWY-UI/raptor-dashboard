# 认证与请求流程

这套应用不要求注册云端账号。电脑推送助手分别校验本机管理页和配对车机。车况共享、蓝牙与局域网传输各自做权限检查。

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
