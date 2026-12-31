<p align="center">
  <img src="../../site/img/icon.png" width="96" alt="Parda">
</p>

<h1 align="center">Parda</h1>

<p align="center">Windows लैपटॉप को Android TV पर कास्ट करें और TV को लैपटॉप से चलाएँ।</p>

<p align="center">
  <a href="https://pardacast.vercel.app">वेबसाइट</a> |
  <a href="https://github.com/Abudora-0/Parda/releases/latest/download/PardaSetup.exe">डाउनलोड</a>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/license-PolyForm%20Noncommercial-8e2339" alt="">
</p>

<p align="center">
  <a href="../../README.md">English</a> |
  <a href="README.ur.md">اردو</a> |
  <b>हिन्दी</b> |
  <a href="README.es.md">Español</a> |
  <a href="README.zh-CN.md">简体中文</a> |
  <a href="README.ar.md">العربية</a> |
  <a href="README.fr.md">Français</a> |
  <a href="README.pt-BR.md">Português</a>
</p>

Parda लैपटॉप की स्क्रीन और आवाज़ TV पर दिखाता है, और TV का रिमोट और कीबोर्ड लैपटॉप पर ले आता है। न विज्ञापन हैं, न खाता।

## यह क्या करता है

- 720p पर स्क्रीन और आवाज़, 60 या 30 फ़्रेम प्रति सेकंड।
- माउस या कीबोर्ड से रिमोट, और TV पर टाइपिंग।
- TV के ऐप खोलना, APK इंस्टॉल करना और स्क्रीनशॉट सहेजना।

## यह कैसे काम करता है

<p align="center">
  <img src="../../assets/how-it-works.svg" alt="Parda: यह कैसे काम करता है">
</p>

1. लैपटॉप केवल स्क्रीन बदलने पर फ़्रेम लेता है और उसे हार्डवेयर से H.264 में बदलता है।
2. फ़्रेम Wi-Fi से TV तक जाता है, TV अपनी वीडियो चिप पर उसे दिखाकर जवाब देता है।
3. तीन फ़्रेम का जवाब न आए तो लैपटॉप रुक जाता है, ताकि देरी बढ़ती न रहे।

## इंस्टॉल करना

[PardaSetup.exe](https://github.com/Abudora-0/Parda/releases/latest/download/PardaSetup.exe) डाउनलोड करके चलाएँ। लैपटॉप और TV एक ही Wi-Fi पर हों। TV पर [parda-tv.apk](https://github.com/Abudora-0/Parda/releases/latest/download/parda-tv.apk) इंस्टॉल करें या ADB debugging चालू करें। इंस्टॉलर पर डिजिटल हस्ताक्षर नहीं हैं, इसलिए Windows चेतावनी दे तो **More info** और फिर **Run anyway** चुनें।

Android फ़ोन के लिए [parda-phone.apk](https://github.com/Abudora-0/Parda/releases/latest/download/parda-phone.apk) भी है (स्क्रीन कास्ट एक असली फ़ोन पर आज़माया गया है, आवाज़ अभी नहीं)। TV ऐप खुली हो तो DLNA वाली दूसरी ऐप्स भी वीडियो, फ़ोटो और गाने TV पर भेज सकती हैं।

## और जानकारी

- यह छोटा अनुवाद है। पूरी जानकारी [अंग्रेज़ी README](../../README.md) में है।
- बग रिपोर्ट और सुझावों का स्वागत है: [CONTRIBUTING](../../CONTRIBUTING.md)
- लाइसेंस: [PolyForm Noncommercial 1.0.0](../../LICENSE) (केवल गैर-व्यावसायिक उपयोग)
