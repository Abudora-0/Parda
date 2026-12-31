<p align="center">
  <img src="../../site/img/icon.png" width="96" alt="Parda">
</p>

<h1 align="center">Parda</h1>

<p align="center">把 Windows 笔记本投屏到 Android 电视，并在笔记本上控制电视。</p>

<p align="center">
  <a href="https://pardacast.vercel.app">网站</a> |
  <a href="https://github.com/Abudora-0/Parda/releases/latest/download/PardaSetup.exe">下载</a>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/license-PolyForm%20Noncommercial-8e2339" alt="">
</p>

<p align="center">
  <a href="../../README.md">English</a> |
  <a href="README.ur.md">اردو</a> |
  <a href="README.hi.md">हिन्दी</a> |
  <a href="README.es.md">Español</a> |
  <b>简体中文</b> |
  <a href="README.ar.md">العربية</a> |
  <a href="README.fr.md">Français</a> |
  <a href="README.pt-BR.md">Português</a>
</p>

Parda 把笔记本的画面和声音送到电视上，同时让你在笔记本上使用电视的遥控器和键盘。没有广告，也无需账号。

## 功能

- 720p 画面和声音，每秒 60 或 30 帧。
- 用鼠标或键盘当遥控器，并在电视上打字。
- 打开电视应用、安装 APK、保存截图。

## 工作原理

<p align="center">
  <img src="../../assets/how-it-works.svg" alt="Parda: 工作原理">
</p>

1. 只有屏幕变化时笔记本才取一帧，并用硬件编码为 H.264。
2. 画面经 Wi-Fi 传到电视，电视用视频芯片显示后回复。
3. 如果有三帧未回复，笔记本会暂停发送，避免延迟越积越多。

## 安装

下载并运行 [PardaSetup.exe](https://github.com/Abudora-0/Parda/releases/latest/download/PardaSetup.exe)。笔记本和电视要在同一个 Wi-Fi 下。在电视上安装 [parda-tv.apk](https://github.com/Abudora-0/Parda/releases/latest/download/parda-tv.apk)，或开启 ADB 调试。安装程序没有签名，如果 Windows 提示风险，请选择 **More info**，再选 **Run anyway**。

另有 Android 手机版：[parda-phone.apk](https://github.com/Abudora-0/Parda/releases/latest/download/parda-phone.apk)（屏幕投射已在一部真机上测试，声音尚未测试）。电视应用打开时，支持 DLNA 的其他应用也可以向电视发送视频、照片和音乐。

## 更多

- 这是简短译文，完整说明见[英文 README](../../README.md)。
- 欢迎反馈问题和提出建议: [CONTRIBUTING](../../CONTRIBUTING.md)
- 许可证: [PolyForm Noncommercial 1.0.0](../../LICENSE)（仅限非商业用途）
