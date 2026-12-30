# 猛龙仪表盘

适配 2023 款哈弗猛龙的 Android 仪表工具，支持油电续航估算、车辆分档学习、透明副屏组件和内网手动推送。当前源码对应车机应用「自学习仪表 · 清欢定制」4.4.3，保留原安装标识与应用名称。

## 快速开始

**[猛龙仪表盘使用说明书](使用说明书.html)** · 下载源码并解压后，用浏览器打开根目录的使用说明书。支持离线查阅和打印。

- [车机设置和使用](docs/4.4.3使用说明.md) · [信号与单位](docs/车辆信号清单.md)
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
