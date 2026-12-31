<p align="center">
  <img src="../../site/img/icon.png" width="96" alt="Parda">
</p>

<h1 align="center">Parda</h1>

<p align="center">Envía la pantalla de un portátil con Windows a un Android TV y controla el televisor desde el portátil.</p>

<p align="center">
  <a href="https://parda-black.vercel.app">Sitio web</a> |
  <a href="https://github.com/Abudora-0/Parda/releases/latest/download/PardaSetup.exe">Descargar</a>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/license-PolyForm%20Noncommercial-8e2339" alt="">
</p>

<p align="center">
  <a href="../../README.md">English</a> |
  <a href="README.ur.md">اردو</a> |
  <a href="README.hi.md">हिन्दी</a> |
  <b>Español</b> |
  <a href="README.zh-CN.md">简体中文</a> |
  <a href="README.ar.md">العربية</a> |
  <a href="README.fr.md">Français</a> |
  <a href="README.pt-BR.md">Português</a>
</p>

Parda pone la pantalla y el sonido del portátil en el televisor, y te da el mando y el teclado del televisor en el portátil. Sin anuncios ni cuenta.

## Qué hace

- Pantalla y sonido en 720p, a 60 o 30 imágenes por segundo.
- Mando a distancia con ratón o teclado, y escritura en el televisor.
- Abre aplicaciones del televisor, instala APK y guarda capturas.

## Cómo funciona

<p align="center">
  <img src="../../assets/how-it-works.svg" alt="Parda: Cómo funciona">
</p>

1. El portátil toma una imagen solo cuando la pantalla cambia y la codifica en H.264 con el hardware.
2. La imagen viaja por Wi-Fi y el televisor responde cuando la ha mostrado.
3. Si hay tres sin respuesta, el portátil espera, para que el retraso no crezca.

## Instalación

Descarga y ejecuta [PardaSetup.exe](https://github.com/Abudora-0/Parda/releases/latest/download/PardaSetup.exe). El portátil y el televisor deben estar en la misma red Wi-Fi. Instala [parda-tv.apk](https://github.com/Abudora-0/Parda/releases/latest/download/parda-tv.apk) en el televisor o activa la depuración ADB. El instalador no está firmado: si Windows avisa, elige **More info** y después **Run anyway**.

También hay una app para teléfonos Android: [parda-phone.apk](https://github.com/Abudora-0/Parda/releases/latest/download/parda-phone.apk) (la captura de pantalla y el sonido aún no se han probado en un teléfono real). Con la app del televisor abierta, otras apps con DLNA pueden enviarle vídeos, fotos y música.

## Más

- Esta es una traducción breve. Todos los detalles están en el [README en inglés](../../README.md).
- Se agradecen los informes de errores y las sugerencias: [CONTRIBUTING](../../CONTRIBUTING.md)
- Licencia: [PolyForm Noncommercial 1.0.0](../../LICENSE) (solo uso no comercial)
