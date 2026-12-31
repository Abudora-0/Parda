<p align="center">
  <img src="../../site/img/icon.png" width="96" alt="Parda">
</p>

<h1 align="center">Parda</h1>

<p align="center">Transmita um notebook Windows para uma Android TV e controle a TV pelo notebook.</p>

<p align="center">
  <a href="https://parda-black.vercel.app">Site</a> |
  <a href="https://github.com/Abudora-0/Parda/releases/latest/download/PardaSetup.exe">Baixar</a>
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
  <a href="README.fr.md">Français</a> |
  <b>Português</b>
</p>

Parda coloca a tela e o som do notebook na TV e traz o controle remoto e o teclado da TV para o notebook. Sem anúncios e sem conta.

## O que faz

- Tela e som em 720p, a 60 ou 30 quadros por segundo.
- Controle remoto por mouse ou teclado, e digitação na TV.
- Abre apps da TV, instala APK e salva capturas de tela.

## Como funciona

<p align="center">
  <img src="../../assets/how-it-works.svg" alt="Parda: Como funciona">
</p>

1. O notebook só captura um quadro quando a tela muda e o codifica em H.264 pelo hardware.
2. O quadro vai por Wi-Fi e a TV responde depois de mostrá-lo.
3. Com três quadros sem resposta, o notebook espera, para o atraso não crescer.

## Instalação

Baixe e execute o [PardaSetup.exe](https://github.com/Abudora-0/Parda/releases/latest/download/PardaSetup.exe). O notebook e a TV precisam estar no mesmo Wi-Fi. Instale o [parda-tv.apk](https://github.com/Abudora-0/Parda/releases/latest/download/parda-tv.apk) na TV ou ative a depuração ADB. O instalador não é assinado: se o Windows avisar, escolha **More info** e depois **Run anyway**.

Há também um app para celular Android: [parda-phone.apk](https://github.com/Abudora-0/Parda/releases/latest/download/parda-phone.apk) (a captura de tela e o som ainda não foram testados em um celular real). Com o app da TV aberto, outros apps com DLNA podem enviar vídeos, fotos e músicas para ela.

## Mais

- Esta é uma tradução resumida. Todos os detalhes estão no [README em inglês](../../README.md).
- Relatos de erros e sugestões são bem-vindos: [CONTRIBUTING](../../CONTRIBUTING.md)
- Licença: [PolyForm Noncommercial 1.0.0](../../LICENSE) (somente uso não comercial)
