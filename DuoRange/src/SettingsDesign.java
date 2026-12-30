package local.menglong.duorange;

import java.util.Locale;

/** Menu presentation only. Screen coordinates and projection preferences stay independent. */
final class SettingsDesign {
    static final int[] COLORS={
        0xff26bd66,0xff1678f6,0xff14a48f,0xffdf579a,0xffff9130,
        0xff21a9d6,0xff5974dd,0xff85868f,0xff2387f7,0xff777987,0xffff4264};
    static final String[] TERMS={
        "错误日志 异常 导出 运行 连接 设置 投射 投屏 开机 自启 启动 车机 轻量 性能 占用 内存 后台 CPU 刷新 外观",
        "屏幕 预览 图片 样式 小组件 参数小组件 圆环 能量条 进度条 自定义数据投射 布局 油量 升数 L 续航 油电 数字 字号 移动 缩放 定位 位置 试投 导入 导出 对位 悬浮 透明度 纯电",
        "自学习 上坡 下坡 长坡 坡段 电池 健康 SOH 容量 保持率 油耗 电耗 剩余油量 升数 记忆 进度 短途 熄火 档案 型号 102 145 校准",
        "音效 提示音 声音 自定义 规则 锁车音效","外放 锁车音效 喇叭 扬声器 车外扬声器 输出诊断 车外 喊话 麦克风 录音 录制 常用语 语音 快捷播放 悬浮键",
        "空调 圆钮 悬浮 快捷 温度 风量","发动机 引擎 转速 功率 前电机 后电机 轴端扭矩 当前可读 自定义数据投射 RPM kW 车辆 数据 车速 时速 挡位 充电 信号 读数 诊断 油耗 电耗 参数 驻车 续航 胎压 电量 油量",
        "长城 工厂 工程 模式","文件 局域网 接收 传输 蓝牙 Bluetooth 发送 手机 热点 WiFi 电脑 服务器 推送 APK","软件 在线 更新 版本 检查 下载 安装 地址 HTTPS APK","支持 帮助 关于 仪表"};
    private SettingsDesign(){}
    static String normalized(String input){
        return input.trim().toLowerCase(Locale.ROOT).replace(" ","").replace("　","");
    }
    static boolean matches(int i,String label,String query){
        if(query.isEmpty())return true;
        return normalized(label).contains(query)||normalized(TERMS[i]).contains(query);
    }
    static boolean groupStart(int i){return i==Console.PAGE_SOUND||i==Console.PAGE_VEHICLE||i==Console.PAGE_FILES;}
    static int sidebar(int width,int density){
        if(width<620)return 0;
        int base=Math.round(width*.228f);
        return Math.min(density==2?362:338,Math.max(width<840?193:230,base)+(density==2&&width>=840?14:0));
    }
    static int rowHeight(int density,int height){
        if(density==2)return 64;
        if(density==1)return Math.max(42,Math.min(51,(height-129)/Console.MENU.length));
        return Math.max(50,Math.min(59,(height-130)/Console.MENU.length));
    }
    static boolean columns(int width,float fontScale){
        return width>=1080&&width-sidebar(width,0)>=Math.round(775*Math.max(1f,fontScale));
    }
    static int gutters(int width){return width<620?14:width<950?20:width<1280?26:36;}
}
