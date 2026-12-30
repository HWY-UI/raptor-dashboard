# 猛龙仪表盘

面向 2023 款哈弗猛龙的 Android 仪表工具。桌面名称为「自学习仪表」。支持油电续航估算、分车自学习、透明副屏投射和内网手动推送。当前车机版 4.4.4，安卓手机助手「仪表收件」1.5。

**[下载 4.4.4 车机 APK](https://github.com/HWY-UI/raptor-dashboard/releases/download/v4.4.4/raptor-dashboard-4.4.4.apk)**　·　[正式版本与校验文件](https://github.com/HWY-UI/raptor-dashboard/releases/latest)　·　[手机助手 APK](https://github.com/HWY-UI/raptor-dashboard/releases/download/v4.4.4/raptor-receiver-1.5.apk)

4.4.3 和更早版本请先手动安装一次新版。以后默认在开机联网后检查正式版，是否下载和安装由车主决定。更新时显示下载进度和校验结果。

- 原车最后 5 km 按对应电量学习。应用的纯电续航按当前电耗折算，同一份保留电量只扣一次。
- 「车辆数据 → 发送诊断」先预览，再选择凭一次性码发到[诊断收件箱](https://raptor-diagnostics.lightoatmeal4096.chatgpt.site/)，或只发到已配对的电脑。也可保存到本机或取消。请勿公开日志、凭据或收件码。

## 快速开始

**[猛龙仪表盘使用说明书](使用说明书.html)** · 下载源码并解压后，用浏览器打开根目录的使用说明书。支持离线查阅和打印。

- [车机设置和使用](docs/4.4.4使用说明.md) · [信号与单位](docs/车辆信号清单.md)
- [电脑推送助手](Computer/使用说明.md) · [认证、请求和凭据](docs/AUTHENTICATION.md)

首次使用请驻车选好副屏，确认组件不会遮挡车速、挡位或警告灯，再启动一次正式投射。此后默认在开机时后台恢复。部分车辆信号、外放设备和副屏权限取决于固件。续航、剩余升数及容量保持率为估算值。

## 从源码构建

准备 Python 3.10 以上、JDK 17 或 21、Android SDK Platform 35 与 Build Tools 35.0.0。设置 JAVA_HOME 和 ANDROID_HOME，在仓库根目录执行以下命令。

```sh
python3 build.py --engine-only
python3 build.py
python3 build.py --receiver
```

第一条只需 Python 和 JDK。后两条分别构建车机和手机应用，并运行相应测试。每次构建使用独立的 build-* 目录。车机端复用 Receiver 的传输代码，请保留两个目录。

默认生成未签名 APK。需要安装时使用自己的签名材料，设置 ANDROID_KEYSTORE 和 ANDROID_KS_PASS_FILE 指向仓库外的文件。不同签名不能覆盖原发行版。仓库不包含发行私钥、个人媒体、配对记录、预编译 APK 或原版反编译资料。

电脑端使用 Python 3 和 OpenSSL，在根目录运行 `python3 Computer/station.py`。仅在可信内网使用，电脑手动发送，车机确认接收。源码版未附更新包，首次启动可用「推送所选文件」。

## 许可证

[GNU GPL 第 3 版](LICENSE) · SPDX-License-Identifier: GPL-3.0-only

## 版本发布

[更新清单与发布检查](docs/RELEASING.md) 说明版本号、签名、资产文件名和安装验证。自行分发时请使用自己的发布源和收件地址，不要把签名材料或云端管理信息放进仓库。
