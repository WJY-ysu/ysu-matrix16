# 燕山点阵 Matrix16

用 STM32F103C8T6 和四片 MAX7219 驱动 16×16 单色屏。默认显示“燕山大学厚德博学求是”，支持 Android BLE / SPP 发字、三种播放模式和掉电保存。

项目由 **WJY**（电路、PCB 与外壳）和 **SZB**（STM32 固件、安卓 App 与字库工具）共同完成；署名使用缩写，已隐藏真实姓名与联系方式。

![16×16 点阵实物显示“燕”字](./images/display.jpg)

## 先运行

[下载固件](release/Matrix16.hex) · [安卓 v1.2](release/Matrix16.apk) · [原理图截图](images/schematic.png)

| 接口 | STM32 端 | 用途 |
| --- | --- | --- |
| 点阵 DIN / CS / CLK | PB9 / PB8 / PB7 | 从 IN 端输入，按顺序接线 |
| 蓝牙 RXD / TXD | PA9 / PA10 | USART1，115200，8N1 |
| 蓝牙 STATE / EN | 留空 | 使用 ZS-040 底板中间四脚 |
| GND | 公共地 | 主控、模块、电源共地 |

洞洞板方案中，主控用 USB 供电，外部稳压 5V 接点阵和所用 ZS-040 底板，蓝牙串口为 3.3V 电平。避免两路 5V 并接。[MAX7219 数据手册](https://www.analog.com/media/en/technical-documentation/data-sheets/max7219-max7221.pdf)规定芯片电源范围为 4.0～5.5V。5V 下输入高电平下限为 3.5V，若点阵没有转换电路，信号线应加 3.3V 转 5V 缓冲器。贴片图中点阵供电标为 VCC，打样前先核对该网和模块输入要求。

1. 在 Keil 5 打开 Matrix16/Matrix16.uvprojx，选 Matrix16，重新编译并下载，也可直接烧录 Matrix16.hex。使用 B 口版固件，复位后应轮播校训。
2. 手机先在系统中配对 SMART_LOCK，断开其他调试器后打开安卓应用，允许附近设备权限。选择带 BLE 标志的模块。若弹出通道列表，按实际服务、写入与通知 UUID 选择。
3. 发送“你好A1”，观察逐字呼吸、向左和向下滚动。一轮结束后恢复校训。GBK 版每条最多 64 字，缺字由应用提示。
4. 点“快速”再关闭逐字呼吸，文字仍应保留。停止发送至少一秒后重新上电，核对速度和开关。三项全关会熄屏。

## 串口自测

| 发送内容 | 预期结果 |
| --- | --- |
| #B=500 | 每字呼吸周期 500 ms，范围 100～10000 |
| #S=30 | 每像素 30 ms，范围 10～1000 |
| #M=6 | 仅左滚和下滚，按位相加，呼吸 1、左滚 2、下滚 4 |
| #Q | 查询设置，默认全开时返回 @M03E8003C7 |
| #R | 恢复默认速度，保留模式 |

按 GBK 发送，每行以 CRLF 结尾。上述回读只确认设置。用户按环境手动调节播放节奏，当前版本没有自动测光。

## 源码与构建

- [固件](Matrix16/README.md) 使用 Keil MDK 5、ARMCC 5.06 update 6、STM32F1xx_DFP 2.2.0。Flash 最后 2 KB 为参数区。切勿以全片擦除测试掉电保存。测试脚本与字体压缩工具见 Matrix16/tools。
- [安卓使用说明](MatrixApp/使用说明.txt)。Windows 下设置 JAVA_HOME 指向 JDK 17，BT 指向 Android Build Tools 35 文件夹，ANDROID_JAR 指向 android-35/android.jar。PowerShell 进入 MatrixApp 执行 ./build.ps1。脚本为本机生成独立签名，不能直接覆盖不同签名的安装包。字库变更后先运行 py make_assets.py。
- 在 MatrixApp 目录运行下列命令测试打包后的字库与协议。首次使用预编译包时将命令中的 Matrix16.apk 改为 ../release/Matrix16.apk。

```powershell
javac --release 8 -encoding UTF-8 -d "$env:TEMP" src/cn/ysu/matrix/Protocol.java src/cn/ysu/matrix/DeviceChoice.java tests/Check.java
java -cp "$env:TEMP" cn.ysu.matrix.Check Matrix16.apk
```

## 制板文件

想自己打板可以直接用这两个工程文件（都在仓库根目录）：

| 文件 | 用什么打开 | 内容 |
| --- | --- | --- |
| [`制板文件-嘉立创.epro2`](制板文件-嘉立创.epro2) | 嘉立创EDA 专业版（导入工程） | 原理图 + PCB，贴片版，推荐 |
| [`制板文件-AD.zip`](制板文件-AD.zip) | 解压后用 Altium Designer（Protel ASCII 工程：`单片机实训/贴片版.PrjPcb`） | 原理图 `P1.schdoc` + PCB `PCB2.pcbdoc` |

打样前请自己复核原理图、封装与丝印（尤其是点阵供电网络标的是 VCC），按嘉立创规则导出 Gerber 下单。

嘉立创开源平台用的项目介绍见 [`嘉立创开源说明.md`](嘉立创开源说明.md)（只含项目整体说明与 App 介绍）。

## 硬件资料

![主板正面三维预览](images/board-front.png)

![背面接口](images/board-back.png)

[PCB 正面](images/pcb-front.png) · [背面走线](images/copper-back.png) · [外壳预览](images/case.png) · [取模界面](images/font.png) · [手机界面](images/app.jpg)

图片供理解布局；PCB 工程见上方「制板文件」，不含外壳模型的生产文件。原创程序采用 [MIT](LICENSE)，第三方材料见 [许可说明](NOTICE.md)。
