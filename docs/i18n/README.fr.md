<p align="center">
  <img src="../../site/img/icon.png" width="96" alt="Parda">
</p>

<h1 align="center">Parda</h1>

<p align="center">Diffusez l'écran d'un portable Windows sur un Android TV et pilotez le téléviseur depuis le portable.</p>

<p align="center">
  <a href="https://parda-black.vercel.app">Site web</a> |
  <a href="https://github.com/Abudora-0/Parda/releases/latest/download/PardaSetup.exe">Télécharger</a>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/license-PolyForm%20Noncommercial-8e2339" alt="">
</p>

<p align="center">
  <a href="../../README.md">English</a> |
  <a href="README.ur.md">اردو</a> |
  <a href="README.hi.md">हिन्दी</a> |
  <a href="README.es.md">Español</a> |
  <a href="README.zh-CN.md">简体中文</a> |
  <a href="README.ar.md">العربية</a> |
  <b>Français</b> |
  <a href="README.pt-BR.md">Português</a>
</p>

Parda affiche l'écran et le son du portable sur le téléviseur, et vous donne la télécommande et le clavier du téléviseur sur le portable. Sans publicité ni compte.

## Ce qu'il fait

- Écran et son en 720p, à 60 ou 30 images par seconde.
- Télécommande à la souris ou au clavier, et saisie de texte sur le téléviseur.
- Ouverture des applications, installation d'APK et captures d'écran.

## Comment ça marche

<p align="center">
  <img src="../../assets/how-it-works.svg" alt="Parda: Comment ça marche">
</p>

1. Le portable ne prend une image que lorsque l'écran change et l'encode en H.264 avec le matériel.
2. L'image passe par le Wi-Fi et le téléviseur répond une fois qu'il l'a affichée.
3. Au-delà de trois images sans réponse, le portable attend, pour que le retard ne s'accumule pas.

## Installation

Téléchargez et lancez [PardaSetup.exe](https://github.com/Abudora-0/Parda/releases/latest/download/PardaSetup.exe). Le portable et le téléviseur doivent être sur le même Wi-Fi. Installez [parda-tv.apk](https://github.com/Abudora-0/Parda/releases/latest/download/parda-tv.apk) sur le téléviseur ou activez le débogage ADB. L'installeur n'est pas signé : si Windows vous avertit, choisissez **More info** puis **Run anyway**.

Il existe aussi une application pour téléphone Android : [parda-phone.apk](https://github.com/Abudora-0/Parda/releases/latest/download/parda-phone.apk) (la capture d'écran et le son n'ont pas encore été essayés sur un vrai téléphone). Quand l'application du téléviseur est ouverte, d'autres applications DLNA peuvent y envoyer vidéos, photos et musique.

## En savoir plus

- Ceci est une traduction abrégée. Tous les détails sont dans le [README en anglais](../../README.md).
- Les signalements de bugs et les suggestions sont les bienvenus: [CONTRIBUTING](../../CONTRIBUTING.md)
- Licence: [PolyForm Noncommercial 1.0.0](../../LICENSE) (usage non commercial uniquement)
